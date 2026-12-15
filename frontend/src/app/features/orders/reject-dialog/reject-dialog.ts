import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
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

import { getErrorMessage } from '../../../shared/models/api-error';
import {
  PurchaseOrderDetail,
  REJECTION_REASON_MAX_LENGTH,
} from '../../../shared/models/purchase-order';
import { ToastService } from '../../../shared/services/toast.service';
import { notBlank } from '../../../shared/validators/not-blank';
import { PurchaseOrderService } from '../purchase-order.service';

/** Ouvre le dialogue pour ce bon à approuver et renvoie le bon refusé (undefined si fermé sans refus). */
export function openRejectDialog(
  dialog: MatDialog,
  order: PurchaseOrderDetail,
): Observable<PurchaseOrderDetail | undefined> {
  return dialog
    .open<RejectDialog, PurchaseOrderDetail, PurchaseOrderDetail>(RejectDialog, {
      data: order,
      width: '32rem',
      maxWidth: '95vw',
    })
    .afterClosed();
}

/**
 * Dialogue « Refuser le bon » (responsable) : le motif est obligatoire, car c'est lui qui dit au magasinier
 * quoi corriger ; il s'affiche ensuite en bandeau sur le brouillon renvoyé. Mêmes bornes que le backend
 * (non vide, 500 caractères au plus).
 * Comme le dialogue de réception, il enregistre lui-même et se ferme avec le bon à jour.
 * Erreur de saisie (400) : il reste ouvert et affiche le message. Autre erreur (409 : bon retiré ou déjà
 * traité entre-temps ; 403 ; 404) : le bon affiché est périmé, il se ferme donc sans résultat (la page
 * recharge le bon) et l'erreur s'affiche dans un message éphémère en bas de l'écran.
 */
@Component({
  selector: 'app-reject-dialog',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
  ],
  templateUrl: './reject-dialog.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RejectDialog {
  private readonly orderService = inject(PurchaseOrderService);
  private readonly dialogRef =
    inject<MatDialogRef<RejectDialog, PurchaseOrderDetail>>(MatDialogRef);
  private readonly toast = inject(ToastService);

  readonly order = inject<PurchaseOrderDetail>(MAT_DIALOG_DATA);
  readonly maxLength = REJECTION_REASON_MAX_LENGTH;

  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  readonly form = new FormGroup({
    // Validators.required affiche l'astérisque ; notBlank refuse en plus un motif fait d'espaces.
    reason: new FormControl('', {
      nonNullable: true,
      validators: [
        Validators.required,
        notBlank,
        Validators.maxLength(REJECTION_REASON_MAX_LENGTH),
      ],
    }),
  });

  /** Motif saisi sous forme de signal, pour le compteur « n / 500 » sous le champ. */
  private readonly reason = toSignal(this.form.controls.reason.valueChanges, { initialValue: '' });
  readonly reasonLength = computed(() => this.reason().length);

  save(): void {
    // Motif invalide : mat-error affiche déjà le message (le formulaire est marqué « soumis »).
    if (this.form.invalid) {
      return;
    }
    this.setSaving(true);
    this.saveError.set(null);
    const reason = this.form.controls.reason.value.trim();
    this.orderService.reject(this.order.id, { reason }).subscribe({
      next: (order) => this.dialogRef.close(order),
      error: (error: unknown) => {
        this.setSaving(false);
        if (error instanceof HttpErrorResponse && error.status === 400) {
          this.saveError.set(getErrorMessage(error));
        } else {
          // Fermer sans résultat fait recharger le bon par la page, qui affiche alors son état réel.
          this.toast.error(error);
          this.dialogRef.close();
        }
      },
    });
  }

  /** Pendant l'enregistrement, Échap et le clic à l'extérieur ne ferment plus le dialogue. */
  private setSaving(saving: boolean): void {
    this.saving.set(saving);
    this.dialogRef.disableClose = saving;
  }
}
