import { CurrencyPipe, DatePipe, DecimalPipe, formatCurrency, formatDate } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  LOCALE_ID,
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

import { AuthService } from '../../../core/auth/auth.service';
import {
  ConfirmDialog,
  ConfirmDialogData,
} from '../../../shared/components/confirm-dialog/confirm-dialog';
import { PageHeader } from '../../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../../shared/components/states/states';
import { getErrorMessage } from '../../../shared/models/api-error';
import {
  availableActions,
  hasReception,
  isPackMultiple,
  isRejectionLatestDecision,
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
import { openRejectDialog } from '../reject-dialog/reject-dialog';

/**
 * Page de détail d'un bon de commande (deux rôles). Ce qui est proposé dépend du statut et du rôle
 * (règles réunies dans availableActions) :
 * - brouillon : lignes modifiables (quantité, ajout, retrait), suppression du brouillon, et validation ;
 *   au-delà du seuil d'approbation, le magasinier soumet le bon au lieu de le valider ;
 * - à approuver : le responsable approuve ou refuse (motif obligatoire), le magasinier peut retirer sa demande ;
 * - validé : réception de la livraison, export PDF et annulation (responsable) ;
 * - reçu partiellement : nouvelle réception, export PDF, ou solde du bon si le reste ne viendra jamais ;
 * - reçu ou soldé : consultation et export PDF ;
 * - annulé : consultation seule (le backend refuse aussi son PDF).
 * Des bandeaux expliquent l'étape du circuit d'approbation : motif d'un refus sur le brouillon renvoyé,
 * attente de la décision sur un bon soumis. Le seuil affiché est celui renvoyé par le serveur.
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
  private readonly locale = inject(LOCALE_ID);
  private readonly authService = inject(AuthService);

  /** Identifiant lu dans l'URL /orders/:id ; NaN si l'URL est fantaisiste (traité comme « introuvable »). */
  private readonly orderId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id'));

  readonly order = signal<PurchaseOrderDetail | null>(null);
  readonly loading = signal(false);
  readonly loadError = signal<string | null>(null);
  readonly notFound = signal(false);
  /** Une action est en cours : les boutons sont désactivés pour éviter un double envoi. */
  readonly busy = signal(false);

  readonly limits = { ORDER_QUANTITY_MIN, ORDER_QUANTITY_MAX };

  /** Le texte des bandeaux d'approbation diffère selon que l'on décide (responsable) ou que l'on attend. */
  readonly isResponsable = this.authService.isResponsable;

  /**
   * Boutons à afficher pour ce bon et ce rôle. Sans utilisateur chargé (cas théorique sous authGuard),
   * on retient le rôle le moins privilégié : au pire un bouton manque, jamais un bouton de trop.
   */
  readonly actions = computed(() => {
    const order = this.order();
    const role = this.authService.currentUser()?.role ?? 'MAGASINIER';
    return order ? availableActions(order, role) : null;
  });
  /** Bandeau de refus : brouillon dont le refus est la dernière décision (voir isRejectionLatestDecision). */
  readonly showRejection = computed(() => {
    const order = this.order();
    return !!order && order.status === 'DRAFT' && isRejectionLatestDecision(order);
  });
  /** Lignes modifiables : brouillon uniquement. */
  readonly canEditLines = computed(() => this.actions()?.edit ?? false);
  /** Les quantités reçues et restantes n'ont de sens qu'après une première livraison. */
  readonly showReceived = computed(() => {
    const order = this.order();
    return !!order && hasReception(order);
  });

  /**
   * Délai du bon, affiché sous « Livraison prévue ». Avant validation, c'est le délai de sa ligne la plus
   * longue, celui qui fixera la date (masqué sans ligne : un « 0 jour(s) » n'aurait pas de sens). Après,
   * c'est le délai appliqué, figé avec la date prévue (absent d'un bon annulé avant d'avoir été validé).
   */
  readonly leadTimeNote = computed(() => {
    const order = this.order();
    if (!order) {
      return null;
    }
    const delay = `Délai : ${order.leadTimeDays} jour(s)`;
    if (order.status === 'DRAFT' || order.status === 'PENDING_APPROVAL') {
      return order.lineCount > 0 ? `${delay} (ligne la plus longue)` : null;
    }
    return order.expectedDeliveryDate ? `${delay} (fixé à la validation)` : null;
  });

  /** Colonnes du tableau des lignes : « Reçu », « Reste » et « Actions » n'apparaissent que lorsqu'elles servent. */
  readonly columns = computed(() => [
    'product',
    'quantity',
    ...(this.showReceived() ? ['quantityReceived', 'remaining'] : []),
    'packSize',
    'unitPrice',
    'lineTotal',
    // Après le total HTVA, comme sur une facture : le taux informe, il n'entre dans aucun montant affiché.
    'vatRate',
    ...(this.canEditLines() ? ['actions'] : []),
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

  /**
   * Un responsable peut valider directement un bon au-delà du seuil : la confirmation le prévient
   * qu'il l'approuve ainsi (le magasinier, lui, n'a pas ce bouton dans ce cas : il soumet le bon).
   */
  confirmValidate(order: PurchaseOrderDetail): void {
    const approvalNote = order.approvalRequired
      ? `Ce bon dépasse le seuil d'approbation (${this.amount(order.approvalThreshold)}) : ` +
        `en le validant, vous l'approuvez. `
      : '';
    this.confirm({
      title: 'Valider le bon',
      message:
        approvalNote +
        `Le bon ${order.reference} (${order.lineCount} ligne(s)) ne sera plus modifiable. ` +
        `La livraison sera prévue dans ${order.leadTimeDays} jour(s), selon le délai le plus long de ses lignes.`,
      confirmLabel: 'Valider',
      danger: false,
    }).subscribe(() =>
      this.runAction(this.orderService.validate(order.id), `Bon ${order.reference} validé.`),
    );
  }

  // --- Circuit d'approbation ---

  confirmSubmit(order: PurchaseOrderDetail): void {
    this.confirm({
      title: 'Soumettre à approbation',
      message:
        `Le bon ${order.reference} s'élève à ${this.amount(order.totalAmount)}, au-delà du seuil ` +
        `d'approbation de ${this.amount(order.approvalThreshold)} : il sera soumis à un responsable, ` +
        `qui l'approuvera ou le refusera. En attendant sa décision, il ne sera plus modifiable.`,
      confirmLabel: 'Soumettre',
      danger: false,
    }).subscribe(() =>
      this.runAction(
        this.orderService.submit(order.id),
        `Bon ${order.reference} soumis à l'approbation d'un responsable.`,
      ),
    );
  }

  confirmWithdraw(order: PurchaseOrderDetail): void {
    this.confirm({
      title: 'Retirer la demande',
      message:
        `Le bon ${order.reference} redeviendra un brouillon modifiable ` +
        `et n'attendra plus l'approbation d'un responsable.`,
      confirmLabel: 'Retirer la demande',
      cancelLabel: 'Garder la demande',
      danger: false,
    }).subscribe(() =>
      this.runAction(
        this.orderService.withdraw(order.id),
        `Demande retirée : le bon ${order.reference} est de nouveau un brouillon.`,
      ),
    );
  }

  /** La date de livraison annoncée est indicative : c'est le serveur qui la fixe à l'approbation. */
  confirmApprove(order: PurchaseOrderDetail): void {
    this.confirm({
      title: 'Approuver le bon',
      message:
        `Le bon ${order.reference} (${this.amount(order.totalAmount)}) sera validé et pourra être ` +
        `envoyé au fournisseur. La livraison sera prévue le ${this.deliveryDateIfValidatedToday(order)}, ` +
        `selon le délai le plus long de ses lignes (${order.leadTimeDays} jour(s)).`,
      confirmLabel: 'Approuver',
      danger: false,
    }).subscribe(() =>
      this.runAction(this.orderService.approve(order.id), `Bon ${order.reference} approuvé.`),
    );
  }

  openReject(order: PurchaseOrderDetail): void {
    openRejectDialog(this.dialog, order).subscribe((updated) =>
      this.applyDialogResult(
        updated,
        `Bon ${order.reference} refusé : il est renvoyé en brouillon au magasinier.`,
      ),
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

  /** Montant au format français (« 1 234,50 € »), pour les textes des boîtes de confirmation. */
  private amount(value: number): string {
    return formatCurrency(value, this.locale, '€', 'EUR');
  }

  /** Aujourd'hui + délai du bon (ligne la plus longue), la règle appliquée par le serveur à la validation. */
  private deliveryDateIfValidatedToday(order: PurchaseOrderDetail): string {
    const date = new Date();
    date.setDate(date.getDate() + order.leadTimeDays);
    return formatDate(date, 'dd/MM/yyyy', this.locale);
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
   * Un 409 (bon validé, approuvé ou annulé entre-temps) ou un 404 (ligne retirée, brouillon supprimé)
   * signifie que le bon a changé depuis un autre poste ; un 403 qu'un bouton affiché n'était plus permis
   * (ex. seuil d'approbation modifié entre-temps). Dans les trois cas, on recharge le bon pour afficher
   * son état réel et les actions qui restent possibles. loadOrder affiche « introuvable » s'il n'existe plus.
   */
  private handleActionError(error: unknown): void {
    this.busy.set(false);
    this.toast.error(error);
    if (error instanceof HttpErrorResponse && [403, 404, 409].includes(error.status)) {
      this.editingLineId.set(null);
      this.loadOrder();
    }
  }
}
