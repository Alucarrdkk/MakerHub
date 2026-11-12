import { CurrencyPipe, DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  signal,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { filter, Observable } from 'rxjs';

import {
  ConfirmDialog,
  ConfirmDialogData,
} from '../../../shared/components/confirm-dialog/confirm-dialog';
import { PageHeader } from '../../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../../shared/components/states/states';
import { getErrorMessage } from '../../../shared/models/api-error';
import {
  hasReception,
  isExportable,
  isPackMultiple,
  isReceivable,
  linesToReceive,
  ORDER_QUANTITY_MAX,
  ORDER_QUANTITY_MIN,
  PURCHASE_ORDER_STATUS_BADGES,
  PURCHASE_ORDER_STATUS_LABELS,
  PurchaseOrderDetail,
  PurchaseOrderLine,
} from '../../../shared/models/purchase-order';
import { ToastService } from '../../../shared/services/toast.service';
import { saveFile } from '../../../shared/utils/save-file';
import { integer } from '../../../shared/validators/number-validators';
import { openAddLineDialog } from '../add-line-dialog/add-line-dialog';
import { PurchaseOrderService } from '../purchase-order.service';
import { openReceptionDialog } from '../reception-dialog/reception-dialog';

/**
 * Page de détail d'un bon de commande (deux rôles). Ce qui est proposé dépend du statut :
 * - brouillon : lignes modifiables (quantité, ajout, retrait), validation ou suppression du brouillon ;
 * - validé : réception de la livraison, export PDF et annulation ;
 * - reçu partiellement : nouvelle réception, export PDF, ou solde du bon si le reste ne viendra jamais ;
 * - reçu ou soldé : consultation et export PDF ;
 * - annulé : consultation seule (le backend refuse aussi son PDF).
 * Dès qu'une livraison a été reçue, le tableau montre par ligne le commandé, le reçu et le reste.
 * Chaque action renvoie le bon à jour, qui remplace simplement celui affiché.
 * La justification des lignes proposées est affichée sous le produit : elle explique la quantité au magasinier.
 */
@Component({
  selector: 'app-order-detail',
  imports: [
    CurrencyPipe,
    DatePipe,
    DecimalPipe,
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatTableModule,
    MatTooltipModule,
    EmptyState,
    ErrorState,
    LoadingState,
    PageHeader,
  ],
  templateUrl: './order-detail.html',
  styleUrl: './order-detail.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrderDetail {
  private readonly orderService = inject(PurchaseOrderService);
  private readonly dialog = inject(MatDialog);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);

  /** Identifiant lu dans l'URL /orders/:id ; NaN si l'URL est fantaisiste (traité comme « introuvable »). */
  private readonly orderId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id'));

  readonly order = signal<PurchaseOrderDetail | null>(null);
  readonly loading = signal(false);
  readonly loadError = signal<string | null>(null);
  readonly notFound = signal(false);
  /** Une action est en cours : les boutons sont désactivés pour éviter un double envoi. */
  readonly busy = signal(false);

  readonly limits = { ORDER_QUANTITY_MIN, ORDER_QUANTITY_MAX };

  readonly isDraft = computed(() => this.order()?.status === 'DRAFT');
  readonly canCancel = computed(() => this.order()?.status === 'VALIDATED');
  readonly canReceive = computed(() => {
    const status = this.order()?.status;
    return !!status && isReceivable(status);
  });
  /** Solder n'a de sens que si une partie est arrivée et que le reste ne viendra plus. */
  readonly canClose = computed(() => this.order()?.status === 'PARTIALLY_RECEIVED');
  /** PDF disponible pour un bon validé, reçu (en partie ou non) ou soldé : même règle que le backend. */
  readonly canExportPdf = computed(() => {
    const status = this.order()?.status;
    return !!status && isExportable(status);
  });
  /** Les quantités reçues et restantes n'ont de sens qu'après une première livraison. */
  readonly showReceived = computed(() => {
    const order = this.order();
    return !!order && hasReception(order);
  });

  /** Colonnes du tableau des lignes : « Reçu », « Reste » et « Actions » n'apparaissent que lorsqu'elles servent. */
  readonly columns = computed(() => [
    'product',
    'quantity',
    ...(this.showReceived() ? ['quantityReceived', 'remaining'] : []),
    'packSize',
    'unitPrice',
    'lineTotal',
    ...(this.isDraft() ? ['actions'] : []),
  ]);

  /** Ligne dont la quantité est en cours de modification (une seule à la fois), ou null. */
  readonly editingLineId = signal<number | null>(null);
  /** Formulaire d'une seule quantité ; un FormGroup pour bénéficier de ngSubmit (touche Entrée). */
  readonly quantityForm = new FormGroup({
    quantity: new FormControl<number | null>(null, [
      Validators.required,
      integer,
      Validators.min(ORDER_QUANTITY_MIN),
      Validators.max(ORDER_QUANTITY_MAX),
    ]),
  });
  private readonly editedQuantity = toSignal(this.quantityForm.controls.quantity.valueChanges, {
    initialValue: null,
  });
  private readonly quantityInput = viewChild<ElementRef<HTMLInputElement>>('quantityInput');

  constructor() {
    this.loadOrder();
  }

  loadOrder(): void {
    if (!Number.isInteger(this.orderId)) {
      this.notFound.set(true);
      return;
    }
    this.loading.set(true);
    this.loadError.set(null);
    this.orderService.getById(this.orderId).subscribe({
      next: (order) => {
        this.order.set(order);
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.loading.set(false);
        if (error instanceof HttpErrorResponse && error.status === 404) {
          this.notFound.set(true);
        } else {
          this.loadError.set(getErrorMessage(error));
        }
      },
    });
  }

  statusLabel(order: PurchaseOrderDetail): string {
    return PURCHASE_ORDER_STATUS_LABELS[order.status];
  }

  statusBadgeClass(order: PurchaseOrderDetail): string {
    return PURCHASE_ORDER_STATUS_BADGES[order.status];
  }

  isPackMultiple(quantity: number, packSize: number): boolean {
    return isPackMultiple(quantity, packSize);
  }

  /** Avertissement pendant la saisie : quantité entière valide mais hors conditionnement. */
  editedQuantityOffPack(line: PurchaseOrderLine): boolean {
    const quantity = this.editedQuantity();
    return Number.isInteger(quantity) && !isPackMultiple(quantity!, line.packSize);
  }

  // --- Lignes (brouillon uniquement) ---

  startEdit(line: PurchaseOrderLine): void {
    this.quantityForm.reset({ quantity: line.quantityOrdered });
    this.editingLineId.set(line.id);
    // Le champ n'existe qu'après le prochain affichage : on y place alors le curseur, texte sélectionné.
    afterNextRender(() => this.quantityInput()?.nativeElement.select(), {
      injector: this.injector,
    });
  }

  cancelEdit(): void {
    this.editingLineId.set(null);
  }

  saveEdit(order: PurchaseOrderDetail, line: PurchaseOrderLine): void {
    // Quantité invalide : mat-error affiche déjà le message (le formulaire est marqué « soumis »).
    if (this.quantityForm.invalid) {
      return;
    }
    const quantity = this.quantityForm.controls.quantity.value!;
    // Rien à envoyer si la quantité n'a pas changé.
    if (quantity === line.quantityOrdered) {
      this.cancelEdit();
      return;
    }
    this.runAction(
      this.orderService.updateLine(order.id, line.id, { quantity }),
      `Quantité de « ${line.name} » modifiée.`,
    );
  }

  confirmDeleteLine(order: PurchaseOrderDetail, line: PurchaseOrderLine): void {
    this.confirm({
      title: 'Retirer une ligne',
      message: `Retirer « ${line.name} » (${line.sku}) du bon ${order.reference} ?`,
      confirmLabel: 'Retirer',
    }).subscribe(() =>
      this.runAction(
        this.orderService.deleteLine(order.id, line.id),
        `« ${line.name} » retiré du bon.`,
      ),
    );
  }

  openAddLine(order: PurchaseOrderDetail): void {
    openAddLineDialog(this.dialog, order).subscribe((updated) =>
      this.applyDialogResult(updated, 'Ligne ajoutée.'),
    );
  }

  // --- Actions sur le bon ---

  confirmValidate(order: PurchaseOrderDetail): void {
    this.confirm({
      title: 'Valider le bon',
      message:
        `Le bon ${order.reference} (${order.lineCount} ligne(s)) ne sera plus modifiable. ` +
        `La livraison sera prévue dans ${order.supplierLeadTimeDays} jour(s), selon le délai du fournisseur.`,
      confirmLabel: 'Valider',
      danger: false,
    }).subscribe(() =>
      this.runAction(this.orderService.validate(order.id), `Bon ${order.reference} validé.`),
    );
  }

  confirmCancel(order: PurchaseOrderDetail): void {
    this.confirm({
      title: 'Annuler le bon',
      message: `Le bon ${order.reference} sera annulé définitivement. Prévenez le fournisseur si la commande lui a déjà été envoyée.`,
      confirmLabel: 'Annuler le bon',
      cancelLabel: 'Garder le bon',
    }).subscribe(() =>
      this.runAction(this.orderService.cancel(order.id), `Bon ${order.reference} annulé.`),
    );
  }

  confirmDeleteDraft(order: PurchaseOrderDetail): void {
    this.confirm({
      title: 'Supprimer le brouillon',
      message: `Le brouillon ${order.reference} et ses ${order.lineCount} ligne(s) seront supprimés définitivement.`,
      confirmLabel: 'Supprimer',
    }).subscribe(() => {
      this.busy.set(true);
      this.orderService.delete(order.id).subscribe({
        next: () => {
          this.toast.success(`Brouillon ${order.reference} supprimé.`);
          this.router.navigate(['/orders']);
        },
        error: (error: unknown) => this.handleActionError(error),
      });
    });
  }

  // --- Réception (bon validé ou reçu partiellement) ---

  openReception(order: PurchaseOrderDetail): void {
    openReceptionDialog(this.dialog, order).subscribe((updated) =>
      this.applyDialogResult(updated, 'Réception enregistrée : le stock a été mis à jour.'),
    );
  }

  confirmClose(order: PurchaseOrderDetail): void {
    const pendingLines = linesToReceive(order).length;
    this.confirm({
      title: 'Solder le bon',
      message:
        `Le bon ${order.reference} passera au statut « Soldé » : le reste de ${pendingLines} ligne(s) ` +
        `ne sera plus attendu ni compté comme « en commande ». Les quantités déjà reçues restent en stock. ` +
        `Cette action est définitive.`,
      confirmLabel: 'Solder le bon',
      cancelLabel: 'Garder le bon',
    }).subscribe(() =>
      this.runAction(this.orderService.close(order.id), `Bon ${order.reference} soldé.`),
    );
  }

  exportPdf(order: PurchaseOrderDetail): void {
    this.busy.set(true);
    this.orderService.getPdf(order.id, `${order.reference}.pdf`).subscribe({
      next: (file) => {
        this.busy.set(false);
        saveFile(file.blob, file.fileName);
      },
      error: (error: unknown) => this.handleActionError(error),
    });
  }

  /** Ouvre la boîte de confirmation ; l'observable n'émet que si l'utilisateur confirme. */
  private confirm(data: ConfirmDialogData): Observable<true> {
    return this.dialog
      .open<ConfirmDialog, ConfirmDialogData, true>(ConfirmDialog, { data })
      .afterClosed()
      .pipe(filter((confirmed): confirmed is true => confirmed === true));
  }

  /**
   * Résultat d'un dialogue qui enregistre lui-même (ajout de ligne, réception) : le bon à jour,
   * ou undefined s'il a été fermé sans enregistrer. Dans ce cas l'action a peut-être échoué parce que
   * le bon a changé ailleurs (ex. validé ou réceptionné depuis un autre poste) : recharger garantit
   * d'afficher son état réel.
   */
  private applyDialogResult(
    updated: PurchaseOrderDetail | undefined,
    successMessage: string,
  ): void {
    if (updated) {
      this.order.set(updated);
      this.toast.success(successMessage);
    } else {
      this.loadOrder();
    }
  }

  /** Exécute une action qui renvoie le bon à jour, puis l'affiche à la place de l'ancien. */
  private runAction(action: Observable<PurchaseOrderDetail>, successMessage: string): void {
    this.busy.set(true);
    action.subscribe({
      next: (order) => {
        this.order.set(order);
        this.busy.set(false);
        this.editingLineId.set(null);
        this.toast.success(successMessage);
      },
      error: (error: unknown) => this.handleActionError(error),
    });
  }

  /**
   * Un 409 (bon validé ou annulé entre-temps) ou un 404 (ligne retirée, brouillon supprimé)
   * signifie que le bon a changé depuis un autre poste : on le recharge pour afficher son état réel
   * et les actions qui restent possibles. loadOrder affiche « introuvable » si le bon n'existe plus.
   */
  private handleActionError(error: unknown): void {
    this.busy.set(false);
    this.toast.error(error);
    if (error instanceof HttpErrorResponse && (error.status === 409 || error.status === 404)) {
      this.editingLineId.set(null);
      this.loadOrder();
    }
  }
}
