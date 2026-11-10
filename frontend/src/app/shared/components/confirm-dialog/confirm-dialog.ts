import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';

/** Textes affichés par la boîte de confirmation. */
export interface ConfirmDialogData {
  title: string;
  message: string;
  confirmLabel: string;
  /** Libellé du bouton de renoncement, « Annuler » par défaut (à changer si l'action est elle-même une annulation). */
  cancelLabel?: string;
  /** Bouton de confirmation en rouge (par défaut) ; false pour une action non destructrice comme une validation. */
  danger?: boolean;
}

/**
 * Boîte de confirmation réutilisable (suppression, validation…).
 * Elle se ferme avec `true` si l'utilisateur confirme, sinon avec `undefined`.
 * Utilisation : dialog.open(ConfirmDialog, { data }).afterClosed()
 */
@Component({
  selector: 'app-confirm-dialog',
  imports: [MatButtonModule, MatDialogModule],
  template: `
    <h2 mat-dialog-title>{{ data.title }}</h2>
    <mat-dialog-content>{{ data.message }}</mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>{{ data.cancelLabel ?? 'Annuler' }}</button>
      <button mat-flat-button [class.danger-button]="data.danger !== false" [mat-dialog-close]="true">
        {{ data.confirmLabel }}
      </button>
    </mat-dialog-actions>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConfirmDialog {
  readonly data = inject<ConfirmDialogData>(MAT_DIALOG_DATA);
}
