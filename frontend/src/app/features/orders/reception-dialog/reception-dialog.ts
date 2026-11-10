import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormArray, FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { ErrorStateMatcher, ShowOnDirtyErrorStateMatcher } from '@angular/material/core';
import { MAT_DIALOG_DATA, MatDialog, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { map, Observable } from 'rxjs';

import { getErrorMessage } from '../../../shared/models/api-error';
import {
  buildReceptionRequest,
  completesOrder,
  linesToReceive,
  PurchaseOrderDetail,
  receivedUnits,
} from '../../../shared/models/purchase-order';
import { NotificationService } from '../../../shared/services/notification.service';
import { integer } from '../../../shared/validators/number-validators';
import { PurchaseOrderService } from '../purchase-order.service';

/** Ouvre le dialogue pour ce bon et renvoie le bon mis à jour (undefined si fermé sans réception). */
export function openReceptionDialog(
  dialog: MatDialog,
  order: PurchaseOrderDetail,
): Observable<PurchaseOrderDetail | undefined> {
  return dialog
    .open<ReceptionDialog, PurchaseOrderDetail, PurchaseOrderDetail>(ReceptionDialog, {
      data: order,
      width: '56rem',
      maxWidth: '95vw',
    })
    .afterClosed();
}

/**
 * Dialogue « Réceptionner la livraison », pensé pour une saisie rapide à l'arrivée du colis :
 * une ligne par produit encore attendu, quantité préremplie avec le reste (le cas le plus fréquent
 * est une livraison complète), qu'on baisse jusqu'à 0 pour ce qui n'est pas arrivé.
 * On ne peut pas dépasser le reste : un surplus livré se saisit en mouvement de stock manuel.
 * Comme les autres dialogues, il enregistre lui-même et se ferme avec le bon à jour.
 * Erreur de saisie (400) : il reste ouvert et affiche le message. Conflit (409, ex. livraison déjà
 * saisie depuis un autre poste) : les restes affichés sont périmés, il se ferme donc sans résultat
 * (la page recharge le bon) et le message s'affiche en notification.
 */
@Component({
  selector: 'app-reception-dialog',
  imports: [
    DecimalPipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
  ],
  // Erreurs affichées dès la frappe (champ modifié) et non à la sortie du champ :
  // le magasinier voit tout de suite qu'il a dépassé le reste.
  providers: [{ provide: ErrorStateMatcher, useClass: ShowOnDirtyErrorStateMatcher }],
  templateUrl: './reception-dialog.html',
  styleUrl: './reception-dialog.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReceptionDialog {
  private readonly orderService = inject(PurchaseOrderService);
  private readonly dialogRef = inject<MatDialogRef<ReceptionDialog, PurchaseOrderDetail>>(MatDialogRef);
  private readonly notification = inject(NotificationService);

  readonly order = inject<PurchaseOrderDetail>(MAT_DIALOG_DATA);

  /** Lignes encore attendues ; leur reste (remainingQuantity) est fourni par le backend. */
  readonly lines = linesToReceive(this.order);

  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  /** Un champ par ligne, dans le même ordre que `lines` : entier de 0 au reste ; vide équivaut à 0. */
  readonly form = new FormGroup({
    quantities: new FormArray(
      this.lines.map(
        ({ remainingQuantity }) =>
          new FormControl<number | null>(remainingQuantity, [
            integer,
            Validators.min(0),
            Validators.max(remainingQuantity),
          ]),
      ),
    ),
  });

  // Valeur et validité du formulaire sous forme de signaux, pour recalculer le résumé à chaque frappe.
  private readonly quantities = toSignal(
    this.form.valueChanges.pipe(map(() => this.form.getRawValue().quantities)),
    { initialValue: this.form.getRawValue().quantities },
  );
  private readonly formStatus = toSignal(this.form.statusChanges, { initialValue: this.form.status });
  readonly invalid = computed(() => this.formStatus() === 'INVALID');

  /** Requête qui serait envoyée maintenant : seules les lignes avec une quantité positive y figurent. */
  readonly request = computed(() =>
    buildReceptionRequest(
      this.lines.map((line, index) => ({ lineId: line.id, quantity: this.quantities()[index] })),
    ),
  );

  /** Résumé affiché avant l'enregistrement, pour vérifier d'un coup d'œil ce qui va être fait. */
  readonly summary = computed(() => {
    const request = this.request();
    return {
      productCount: request.lines.length,
      units: receivedUnits(request),
      completesOrder: completesOrder(this.order, request),
    };
  });

  /** Rien à enregistrer si tout est à 0, ni tant qu'une quantité est hors bornes. */
  readonly canSave = computed(() => !this.invalid() && this.summary().productCount > 0);

  /** Raccourci : tout est arrivé (valeur initiale du dialogue). */
  receiveAll(): void {
    this.form.controls.quantities.setValue(this.lines.map((line) => line.remainingQuantity));
  }

  /** Raccourci : partir de zéro quand seuls quelques produits sont arrivés. */
  clearAll(): void {
    this.form.controls.quantities.setValue(this.lines.map(() => 0));
  }

  save(): void {
    if (!this.canSave()) {
      return;
    }
    this.setSaving(true);
    this.saveError.set(null);
    this.orderService.receive(this.order.id, this.request()).subscribe({
      next: (order) => this.dialogRef.close(order),
      error: (error: unknown) => {
        this.setSaving(false);
        if (error instanceof HttpErrorResponse && error.status === 409) {
          // Fermer sans résultat fait recharger le bon par la page : rouvrir le dialogue repartira
          // des restes à jour au lieu de quantités préremplies devenues fausses.
          this.notification.error(error);
          this.dialogRef.close();
        } else {
          this.saveError.set(getErrorMessage(error));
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
