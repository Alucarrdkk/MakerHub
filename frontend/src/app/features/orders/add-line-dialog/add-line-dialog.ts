import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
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
  isPackMultiple,
  ORDER_QUANTITY_MAX,
  ORDER_QUANTITY_MIN,
  productsAvailableForOrder,
  PurchaseOrderDetail,
} from '../../../shared/models/purchase-order';
import { integer } from '../../../shared/validators/number-validators';
import { ProductService } from '../../products/product.service';
import { PurchaseOrderService } from '../purchase-order.service';

/** Ouvre le dialogue pour ce brouillon et renvoie le bon mis à jour (undefined si annulé). */
export function openAddLineDialog(
  dialog: MatDialog,
  order: PurchaseOrderDetail,
): Observable<PurchaseOrderDetail | undefined> {
  return dialog
    .open<AddLineDialog, PurchaseOrderDetail, PurchaseOrderDetail>(AddLineDialog, {
      data: order,
      width: '32rem',
    })
    .afterClosed();
}

/**
 * Dialogue d'ajout d'une ligne à un brouillon. Le sélecteur ne propose que les produits du fournisseur
 * du bon qui n'y sont pas encore (productsAvailableForOrder) : le backend refuserait les autres.
 * La quantité est préremplie avec un colis ; une quantité hors conditionnement est signalée sans être bloquée.
 */
@Component({
  selector: 'app-add-line-dialog',
  imports: [
    DecimalPipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    ProductPicker,
  ],
  templateUrl: './add-line-dialog.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AddLineDialog {
  private readonly orderService = inject(PurchaseOrderService);
  private readonly productService = inject(ProductService);
  private readonly dialogRef =
    inject<MatDialogRef<AddLineDialog, PurchaseOrderDetail>>(MatDialogRef);

  readonly order = inject<PurchaseOrderDetail>(MAT_DIALOG_DATA);
  readonly limits = { ORDER_QUANTITY_MIN, ORDER_QUANTITY_MAX };

  /** Produits proposés ; null tant que la liste n'est pas chargée (pour ne pas afficher « aucun produit » trop tôt). */
  readonly products = signal<Product[] | null>(null);
  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  readonly form = new FormGroup({
    // Validators.required affiche l'astérisque ; productSelected exige en plus un produit de la liste.
    product: new FormControl<ProductPickerValue>(null, [Validators.required, productSelected]),
    quantity: new FormControl<number | null>(null, [
      Validators.required,
      integer,
      Validators.min(ORDER_QUANTITY_MIN),
      Validators.max(ORDER_QUANTITY_MAX),
    ]),
  });

  /** Valeur du formulaire sous forme de signal, pour l'avertissement de conditionnement sans abonnement manuel. */
  private readonly formValue = toSignal(this.form.valueChanges, {
    initialValue: this.form.getRawValue(),
  });
  readonly selectedProduct = computed(() => asProduct(this.formValue().product ?? null));

  /** Vrai si une quantité entière est saisie mais ne tombe pas sur un nombre entier de colis. */
  readonly offPackQuantity = computed(() => {
    const product = this.selectedProduct();
    const quantity = this.formValue().quantity;
    return !!product && Number.isInteger(quantity) && !isPackMultiple(quantity!, product.packSize);
  });

  constructor() {
    this.productService.getAll().subscribe({
      next: (products) => this.products.set(productsAvailableForOrder(products, this.order)),
      error: (error: unknown) => this.saveError.set(getErrorMessage(error)),
    });
    this.prefillQuantityWithPackSize();
  }

  save(): void {
    // Formulaire invalide : mat-error affiche déjà les messages (le formulaire est marqué « soumis »).
    if (this.form.invalid) {
      return;
    }
    const { product, quantity } = this.form.getRawValue();
    this.setSaving(true);
    this.saveError.set(null);
    // Les « ! » sont sûrs : productSelected et Validators.required viennent d'être vérifiés.
    this.orderService
      .addLine(this.order.id, { productId: asProduct(product)!.id, quantity: quantity! })
      .subscribe({
        next: (order) => this.dialogRef.close(order),
        error: (error: unknown) => {
          this.setSaving(false);
          this.saveError.set(getErrorMessage(error));
        },
      });
  }

  /**
   * Au choix d'un produit, la quantité vaut un colis : c'est le minimum raisonnable à commander,
   * et l'utilisateur part d'une valeur qui respecte déjà le conditionnement.
   */
  private prefillQuantityWithPackSize(): void {
    this.form.controls.product.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => {
      const product = asProduct(value);
      if (product) {
        this.form.controls.quantity.setValue(product.packSize);
      }
    });
  }

  /** Pendant l'enregistrement, Échap et le clic à l'extérieur ne ferment plus le dialogue. */
  private setSaving(saving: boolean): void {
    this.saving.set(saving);
    this.dialogRef.disableClose = saving;
  }
}
