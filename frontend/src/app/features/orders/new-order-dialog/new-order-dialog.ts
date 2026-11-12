import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatSelectModule } from '@angular/material/select';
import { Observable } from 'rxjs';

import { getErrorMessage } from '../../../shared/models/api-error';
import { PurchaseOrderDetail } from '../../../shared/models/purchase-order';
import { Supplier } from '../../../shared/models/supplier';
import { SupplierService } from '../../suppliers/supplier.service';
import { PurchaseOrderService } from '../purchase-order.service';

/** Ouvre le dialogue et renvoie le brouillon créé (undefined si annulé). */
export function openNewOrderDialog(dialog: MatDialog): Observable<PurchaseOrderDetail | undefined> {
  return dialog
    .open<NewOrderDialog, void, PurchaseOrderDetail>(NewOrderDialog, { width: '28rem' })
    .afterClosed();
}

/**
 * Dialogue « Nouveau bon » : un bon est toujours adressé à un seul fournisseur, c'est donc
 * la seule information demandée. Il crée lui-même le brouillon vide et se ferme avec son détail ;
 * en cas d'erreur, il reste ouvert et affiche le message du backend.
 */
@Component({
  selector: 'app-new-order-dialog',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatSelectModule,
  ],
  template: `
    <form [formGroup]="form" (ngSubmit)="save()" novalidate>
      <h2 mat-dialog-title>Nouveau bon de commande</h2>

      <mat-dialog-content class="form-column">
        @if (saveError(); as message) {
          <div class="error-banner" role="alert">
            <mat-icon aria-hidden="true">error_outline</mat-icon>
            <span>{{ message }}</span>
          </div>
        }

        <mat-form-field>
          <mat-label>Fournisseur</mat-label>
          <mat-select formControlName="supplierId">
            @for (supplier of suppliers(); track supplier.id) {
              <mat-option [value]="supplier.id">{{ supplier.name }}</mat-option>
            }
          </mat-select>
          <mat-hint>Les lignes s'ajoutent ensuite, sur la page du bon.</mat-hint>
          <mat-error>Le fournisseur est obligatoire.</mat-error>
        </mat-form-field>
      </mat-dialog-content>

      <mat-dialog-actions align="end">
        <button mat-button type="button" mat-dialog-close>Annuler</button>
        <button mat-flat-button type="submit" [disabled]="saving()">
          {{ saving() ? 'Création…' : 'Créer le brouillon' }}
        </button>
      </mat-dialog-actions>
    </form>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NewOrderDialog {
  private readonly orderService = inject(PurchaseOrderService);
  private readonly supplierService = inject(SupplierService);
  private readonly dialogRef = inject<MatDialogRef<NewOrderDialog, PurchaseOrderDetail>>(MatDialogRef);

  readonly form = new FormGroup({
    supplierId: new FormControl<number | null>(null, Validators.required),
  });
  readonly suppliers = signal<Supplier[]>([]);
  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  constructor() {
    this.supplierService.getAll().subscribe({
      next: (suppliers) => this.suppliers.set(suppliers),
      error: (error: unknown) => this.saveError.set(getErrorMessage(error)),
    });
  }

  save(): void {
    // Formulaire invalide : mat-error affiche déjà le message (le formulaire est marqué « soumis »).
    if (this.form.invalid) {
      return;
    }
    this.setSaving(true);
    this.saveError.set(null);
    // Le « ! » est sûr : Validators.required vient d'être vérifié.
    this.orderService.create({ supplierId: this.form.controls.supplierId.value! }).subscribe({
      next: (order) => this.dialogRef.close(order),
      error: (error: unknown) => {
        this.setSaving(false);
        this.saveError.set(getErrorMessage(error));
      },
    });
  }

  /** Pendant la création, Échap et le clic à l'extérieur ne ferment plus le dialogue (bon créé sans être ouvert). */
  private setSaving(saving: boolean): void {
    this.saving.set(saving);
    this.dialogRef.disableClose = saving;
  }
}
