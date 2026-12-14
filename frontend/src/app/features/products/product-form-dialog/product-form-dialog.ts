import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';

import { getErrorMessage } from '../../../shared/models/api-error';
import {
  DEFAULT_VAT_RATE,
  LEAD_TIME_MAX,
  LEAD_TIME_MIN,
  Product,
  ProductRequest,
  VAT_RATE_OPTIONS,
  VatRate,
} from '../../../shared/models/product';
import { QUANTITY_MAX } from '../../../shared/models/quantity-limits';
import { Supplier } from '../../../shared/models/supplier';
import { integer, maxDecimals } from '../../../shared/validators/number-validators';
import { notBlank } from '../../../shared/validators/not-blank';
import { SupplierService } from '../../suppliers/supplier.service';
import { ProductService } from '../product.service';

/** Mêmes limites que les annotations de validation du DTO du backend. */
const SKU_MAX = 30;
const NAME_MAX = 150;
const UNIT_MAX = 20;
const MIN_THRESHOLD_MIN = 0;
const MIN_THRESHOLD_MAX = QUANTITY_MAX;
const PACK_SIZE_MIN = 1;
const PACK_SIZE_MAX = QUANTITY_MAX;
const PRICE_MIN = 0;
const PRICE_DECIMALS = 2;

/** Données d'ouverture du dialogue : le produit à modifier, ou null pour une création. */
export interface ProductFormDialogData {
  product: Product | null;
}

/**
 * Dialogue de création / modification d'un produit.
 * Il charge la liste des fournisseurs pour le sélecteur, puis enregistre lui-même via ProductService :
 * en cas d'erreur (ex. référence déjà utilisée), il reste ouvert et affiche le message du backend ;
 * en cas de succès, il se ferme avec `true`.
 * Le stock actuel n'est pas modifiable ici : il n'évolue que par les mouvements de stock.
 *
 * Délai de livraison : c'est celui du produit qui sert aux calculs. En création, il est pré-rempli avec le
 * délai habituel du fournisseur choisi et le suit tant que l'utilisateur n'a pas touché au champ ; en
 * modification, il garde la valeur enregistrée (changer de fournisseur ne le modifie pas).
 */
@Component({
  selector: 'app-product-form-dialog',
  imports: [
    DecimalPipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatSelectModule,
  ],
  templateUrl: './product-form-dialog.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProductFormDialog {
  private readonly productService = inject(ProductService);
  private readonly supplierService = inject(SupplierService);
  private readonly dialogRef = inject<MatDialogRef<ProductFormDialog, boolean>>(MatDialogRef);

  /** Produit modifié ; null en création. */
  readonly editedProduct = inject<ProductFormDialogData>(MAT_DIALOG_DATA).product;
  readonly isEditMode = this.editedProduct !== null;
  readonly limits = {
    SKU_MAX,
    NAME_MAX,
    UNIT_MAX,
    MIN_THRESHOLD_MIN,
    MIN_THRESHOLD_MAX,
    PACK_SIZE_MIN,
    PACK_SIZE_MAX,
    PRICE_MIN,
    PRICE_DECIMALS,
    LEAD_TIME_MIN,
    LEAD_TIME_MAX,
  };

  readonly vatRateOptions = VAT_RATE_OPTIONS;

  readonly suppliers = signal<Supplier[]>([]);
  readonly suppliersLoaded = signal(false);
  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  private readonly formBuilder = inject(NonNullableFormBuilder);
  readonly form = this.formBuilder.group({
    // Validators.required en plus de notBlank : il affiche l'astérisque « obligatoire » (voir notBlank).
    sku: [
      this.editedProduct?.sku ?? '',
      [Validators.required, notBlank, Validators.maxLength(SKU_MAX)],
    ],
    name: [
      this.editedProduct?.name ?? '',
      [Validators.required, notBlank, Validators.maxLength(NAME_MAX)],
    ],
    unit: [
      this.editedProduct?.unit ?? '',
      [Validators.required, notBlank, Validators.maxLength(UNIT_MAX)],
    ],
    // Valeurs par défaut d'un nouveau produit : pas de seuil d'alerte, vendu à l'unité.
    minThreshold: this.formBuilder.control<number | null>(this.editedProduct?.minThreshold ?? 0, [
      Validators.required,
      integer,
      Validators.min(MIN_THRESHOLD_MIN),
      Validators.max(MIN_THRESHOLD_MAX),
    ]),
    packSize: this.formBuilder.control<number | null>(this.editedProduct?.packSize ?? 1, [
      Validators.required,
      integer,
      Validators.min(PACK_SIZE_MIN),
      Validators.max(PACK_SIZE_MAX),
    ]),
    unitPrice: this.formBuilder.control<number | null>(this.editedProduct?.unitPrice ?? null, [
      Validators.required,
      Validators.min(PRICE_MIN),
      maxDecimals(PRICE_DECIMALS),
    ]),
    // Taux normal par défaut à la création ; null reste possible pour que « obligatoire » soit vérifié.
    vatRate: this.formBuilder.control<VatRate | null>(
      this.editedProduct?.vatRate ?? DEFAULT_VAT_RATE,
      [Validators.required],
    ),
    // Vide en création tant qu'aucun fournisseur n'est choisi : il sera alors pré-rempli (voir followSupplierLeadTime).
    leadTimeDays: this.formBuilder.control<number | null>(this.editedProduct?.leadTimeDays ?? null, [
      Validators.required,
      integer,
      Validators.min(LEAD_TIME_MIN),
      Validators.max(LEAD_TIME_MAX),
    ]),
    supplierId: this.formBuilder.control<number | null>(this.editedProduct?.supplierId ?? null, [
      Validators.required,
    ]),
  });

  private readonly selectedSupplierId = toSignal(this.form.controls.supplierId.valueChanges, {
    initialValue: this.form.controls.supplierId.value,
  });

  /** Fournisseur choisi, pour rappeler son délai habituel sous le champ « Délai de livraison ». */
  readonly selectedSupplier = computed(
    () => this.suppliers().find((supplier) => supplier.id === this.selectedSupplierId()) ?? null,
  );

  constructor() {
    this.loadSuppliers();
    if (!this.isEditMode) {
      this.followSupplierLeadTime();
    }
  }

  save(): void {
    // Formulaire invalide : mat-error affiche déjà les messages (le formulaire est marqué « soumis »).
    if (this.form.invalid) {
      return;
    }
    const request = this.buildRequest();
    const call = this.editedProduct
      ? this.productService.update(this.editedProduct.id, request)
      : this.productService.create(request);

    this.setSaving(true);
    this.saveError.set(null);
    call.subscribe({
      next: () => this.dialogRef.close(true),
      error: (error: unknown) => {
        this.setSaving(false);
        this.saveError.set(getErrorMessage(error));
      },
    });
  }

  /**
   * Pendant l'enregistrement, Échap et le clic à l'extérieur ne ferment plus le dialogue :
   * sinon l'élément serait enregistré sans message de confirmation ni rafraîchissement de la liste.
   */
  private setSaving(saving: boolean): void {
    this.saving.set(saving);
    this.dialogRef.disableClose = saving;
  }

  /**
   * En création, recopie le délai habituel du fournisseur choisi dans le champ du produit.
   * Le champ « dirty » signifie que l'utilisateur l'a modifié lui-même (setValue ne le marque pas) :
   * on ne remplace alors jamais sa saisie.
   */
  private followSupplierLeadTime(): void {
    const leadTimeControl = this.form.controls.leadTimeDays;
    this.form.controls.supplierId.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((supplierId) => {
        const supplier = this.suppliers().find((candidate) => candidate.id === supplierId);
        if (supplier && !leadTimeControl.dirty) {
          leadTimeControl.setValue(supplier.leadTimeDays);
        }
      });
  }

  private loadSuppliers(): void {
    this.supplierService.getAll().subscribe({
      next: (suppliers) => {
        this.suppliers.set(suppliers);
        this.suppliersLoaded.set(true);
      },
      // Sans fournisseurs, le produit ne peut pas être enregistré : on l'explique dans le bandeau d'erreur.
      error: (error: unknown) => this.saveError.set(getErrorMessage(error)),
    });
  }

  /**
   * Les espaces autour des textes sont retirés. Le backend le fait aussi (et compare les références
   * sans tenir compte de la casse) ; le faire ici envoie simplement les valeurs telles qu'elles seront enregistrées.
   */
  private buildRequest(): ProductRequest {
    const { sku, name, unit, minThreshold, packSize, unitPrice, vatRate, leadTimeDays, supplierId } =
      this.form.getRawValue();
    // Les « ! » sont sûrs : Validators.required a été vérifié par save().
    return {
      sku: sku.trim(),
      name: name.trim(),
      unit: unit.trim(),
      minThreshold: minThreshold!,
      packSize: packSize!,
      unitPrice: unitPrice!,
      vatRate: vatRate!,
      leadTimeDays: leadTimeDays!,
      supplierId: supplierId!,
    };
  }
}
