import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormGroupDirective,
  NgForm,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { ErrorStateMatcher } from '@angular/material/core';
import {
  MAT_DIALOG_DATA,
  MatDialog,
  MatDialogModule,
  MatDialogRef,
} from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { Observable } from 'rxjs';

import {
  asProduct,
  ProductPicker,
  ProductPickerValue,
  productSelected,
} from '../../../shared/components/product-picker/product-picker';
import { getErrorMessage } from '../../../shared/models/api-error';
import { Product } from '../../../shared/models/product';
import {
  StockMovement,
  stockAfterMovement,
  StockMovementRequest,
  StockMovementType,
} from '../../../shared/models/stock-movement';
import { integer } from '../../../shared/validators/number-validators';
import { ProductService } from '../../products/product.service';
import { StockMovementService } from '../stock-movement.service';

/** Mêmes limites que les annotations de validation du DTO du backend. */
const QUANTITY_MIN = 1;
// Plafond du backend : bloque une faute de frappe (zéros en trop) avant qu'elle ne fausse le stock.
const QUANTITY_MAX = 1_000_000;
const REASON_MAX = 200;

/** Données d'ouverture : produit et type présélectionnés, tous deux facultatifs. */
export interface StockMovementDialogData {
  product?: Product | null;
  type?: StockMovementType;
}

/**
 * Contrôle immédiat d'une sortie : la quantité ne doit pas dépasser le stock connu du produit.
 * Validateur posé sur le formulaire entier car il croise trois champs (produit, type, quantité).
 * Le backend reste l'arbitre : le stock a pu changer depuis le chargement (réponse 409).
 */
export function stockAvailable(form: AbstractControl): ValidationErrors | null {
  const product = asProduct(form.get('product')?.value ?? null);
  const type = form.get('type')?.value;
  const quantity = form.get('quantity')?.value;
  if (!product || type !== 'OUT' || typeof quantity !== 'number') {
    return null;
  }
  return quantity > product.currentStock
    ? { insufficientStock: { available: product.currentStock } }
    : null;
}

/**
 * L'erreur « stock insuffisant » appartient au formulaire, pas au champ quantité :
 * sans ce matcher, mat-error ne l'afficherait pas sous la quantité.
 * Elle apparaît dès la frappe (dirty) pour prévenir le magasinier avant l'enregistrement.
 */
class QuantityErrorStateMatcher implements ErrorStateMatcher {
  isErrorState(control: AbstractControl | null, form: FormGroupDirective | NgForm | null): boolean {
    if (!control) {
      return false;
    }
    const invalid = control.invalid || !!control.parent?.hasError('insufficientStock');
    return invalid && (control.dirty || control.touched || !!form?.submitted);
  }
}

/**
 * Ouvre le dialogue et renvoie le mouvement créé (undefined si annulé).
 * Partagé par la page des mouvements et la page des produits pour garder les mêmes réglages.
 */
export function openStockMovementDialog(
  dialog: MatDialog,
  data: StockMovementDialogData = {},
): Observable<StockMovement | undefined> {
  return dialog
    .open<StockMovementDialog, StockMovementDialogData, StockMovement>(StockMovementDialog, {
      data,
      width: '32rem',
      // Produit déjà choisi : le curseur va directement dans la quantité (saisie rapide).
      autoFocus: data.product ? 'input[formControlName="quantity"]' : 'first-tabbable',
    })
    .afterClosed();
}

/** Message de confirmation après enregistrement : on rappelle le nouveau stock, l'information utile au magasinier. */
export function stockMovementSavedMessage(movement: StockMovement): string {
  return `Mouvement enregistré. Nouveau stock de « ${movement.productName} » : ${movement.stockAfter} ${movement.unit}.`;
}

/**
 * Dialogue de saisie d'un mouvement de stock (entrée ou sortie), pensé pour une saisie rapide.
 * Il charge les produits pour le sélecteur, affiche le stock actuel et l'aperçu du stock après mouvement,
 * puis enregistre lui-même : en cas d'erreur (ex. 409 stock insuffisant), il reste ouvert et affiche
 * le message du backend ; en cas de succès, il se ferme avec le mouvement créé.
 */
@Component({
  selector: 'app-stock-movement-dialog',
  imports: [
    DecimalPipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatButtonToggleModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    ProductPicker,
  ],
  templateUrl: './stock-movement-dialog.html',
  styleUrl: './stock-movement-dialog.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StockMovementDialog {
  private readonly stockMovementService = inject(StockMovementService);
  private readonly productService = inject(ProductService);
  private readonly dialogRef =
    inject<MatDialogRef<StockMovementDialog, StockMovement>>(MatDialogRef);
  private readonly data = inject<StockMovementDialogData>(MAT_DIALOG_DATA);

  readonly limits = { QUANTITY_MIN, QUANTITY_MAX, REASON_MAX };
  readonly quantityErrorMatcher = new QuantityErrorStateMatcher();

  readonly products = signal<Product[]>([]);
  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  private readonly formBuilder = inject(NonNullableFormBuilder);
  readonly form = this.formBuilder.group(
    {
      // Validators.required affiche l'astérisque ; productSelected exige en plus un produit de la liste.
      product: this.formBuilder.control<ProductPickerValue>(this.data.product ?? null, [
        Validators.required,
        productSelected,
      ]),
      // Sortie par défaut : les entrées viendront surtout des réceptions de commandes.
      type: this.formBuilder.control<StockMovementType>(this.data.type ?? 'OUT'),
      quantity: this.formBuilder.control<number | null>(null, [
        Validators.required,
        integer,
        Validators.min(QUANTITY_MIN),
        Validators.max(QUANTITY_MAX),
      ]),
      reason: ['', Validators.maxLength(REASON_MAX)],
    },
    { validators: stockAvailable },
  );

  /** Valeur du formulaire sous forme de signal, pour calculer l'aperçu sans abonnement manuel. */
  private readonly formValue = toSignal(this.form.valueChanges, {
    initialValue: this.form.getRawValue(),
  });

  readonly selectedProduct = computed(() => asProduct(this.formValue().product ?? null));

  /** Stock prévu après le mouvement ; null tant que le produit ou une quantité valide manque. */
  readonly stockAfter = computed(() => {
    const product = this.selectedProduct();
    const { type, quantity } = this.formValue();
    // Mêmes bornes que les validateurs : pas d'aperçu pour une quantité que le formulaire refusera.
    const quantityIsValid =
      typeof quantity === 'number' &&
      Number.isInteger(quantity) &&
      quantity >= QUANTITY_MIN &&
      quantity <= QUANTITY_MAX;
    if (!product || !type || !quantityIsValid) {
      return null;
    }
    return stockAfterMovement(product.currentStock, type, quantity);
  });

  constructor() {
    this.loadProducts();
  }

  save(): void {
    // Formulaire invalide : mat-error affiche déjà les messages (le formulaire est marqué « soumis »).
    if (this.form.invalid) {
      return;
    }
    this.setSaving(true);
    this.saveError.set(null);
    this.stockMovementService.create(this.buildRequest()).subscribe({
      next: (movement) => this.dialogRef.close(movement),
      error: (error: unknown) => {
        this.setSaving(false);
        this.saveError.set(getErrorMessage(error));
        // 409 : le stock a changé depuis l'ouverture (autre saisie en parallèle).
        // On recharge pour que le stock affiché et le contrôle immédiat repartent du stock réel.
        if (error instanceof HttpErrorResponse && error.status === 409) {
          this.loadProducts();
        }
      },
    });
  }

  /**
   * Pendant l'enregistrement, Échap et le clic à l'extérieur ne ferment plus le dialogue :
   * sinon le mouvement serait enregistré sans message de confirmation ni rafraîchissement de la liste.
   */
  private setSaving(saving: boolean): void {
    this.saving.set(saving);
    this.dialogRef.disableClose = saving;
  }

  private loadProducts(): void {
    this.productService.getAll().subscribe({
      next: (products) => {
        this.products.set(products);
        this.refreshSelectedProduct(products);
      },
      error: (error: unknown) => this.saveError.set(getErrorMessage(error)),
    });
  }

  /**
   * Le produit présélectionné a pu être chargé plus tôt par la page appelante :
   * on le remplace par sa version fraîche pour contrôler la quantité sur le stock réel.
   */
  private refreshSelectedProduct(products: Product[]): void {
    const selected = asProduct(this.form.controls.product.value);
    const fresh = selected && products.find((product) => product.id === selected.id);
    if (fresh) {
      this.form.controls.product.setValue(fresh);
    }
  }

  private buildRequest(): StockMovementRequest {
    const { product, type, quantity, reason } = this.form.getRawValue();
    // Les « ! » sont sûrs : productSelected et Validators.required ont été vérifiés par save().
    // Un motif vide est envoyé à null : « pas de motif » plutôt qu'un texte vide.
    return {
      productId: asProduct(product)!.id,
      type,
      quantity: quantity!,
      reason: reason.trim() || null,
    };
  }
}
