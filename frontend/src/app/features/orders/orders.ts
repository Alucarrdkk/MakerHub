import { CurrencyPipe, DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { Router, RouterLink } from '@angular/router';
import { catchError, of, switchMap, tap } from 'rxjs';

import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import {
  PURCHASE_ORDER_STATUS_BADGES,
  PURCHASE_ORDER_STATUS_LABELS,
  proposalResultMessage,
  PurchaseOrderStatus,
  PurchaseOrderSummary,
} from '../../shared/models/purchase-order';
import { ToastService } from '../../shared/services/toast.service';
import { openNewOrderDialog } from './new-order-dialog/new-order-dialog';
import { PurchaseOrderService } from './purchase-order.service';

/** Valeur du filtre de statut : 'ALL' pour « Tous », sinon le statut envoyé au serveur. */
type StatusFilter = PurchaseOrderStatus | 'ALL';

/** Filtres proposés au-dessus du tableau, dans l'ordre du cycle de vie d'un bon. */
const STATUS_FILTERS: { value: StatusFilter; label: string }[] = [
  { value: 'ALL', label: 'Tous' },
  { value: 'DRAFT', label: 'Brouillons' },
  { value: 'VALIDATED', label: 'Validés' },
  { value: 'PARTIALLY_RECEIVED', label: 'Reçus partiellement' },
  { value: 'RECEIVED', label: 'Reçus' },
  { value: 'CLOSED', label: 'Soldés' },
  { value: 'CANCELLED', label: 'Annulés' },
];

/**
 * Page « Bons de commande » (deux rôles) : liste filtrable par statut (filtre fait par le serveur),
 * génération automatique des propositions à partir des prévisions, et création d'un bon à la main.
 * Le travail sur un bon (lignes, validation, réception, PDF) se fait sur sa page de détail.
 */
@Component({
  selector: 'app-orders',
  imports: [
    CurrencyPipe,
    DatePipe,
    RouterLink,
    MatButtonModule,
    MatButtonToggleModule,
    MatIconModule,
    MatProgressBarModule,
    MatTableModule,
    EmptyState,
    ErrorState,
    LoadingState,
    PageHeader,
  ],
  templateUrl: './orders.html',
  styleUrl: './orders.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Orders {
  private readonly orderService = inject(PurchaseOrderService);
  private readonly dialog = inject(MatDialog);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);

  /** Ordre des colonnes affichées par mat-table. */
  readonly columns = [
    'reference',
    'supplierName',
    'status',
    'createdAt',
    'expectedDeliveryDate',
    'lineCount',
    'totalAmount',
  ];
  readonly statusFilters = STATUS_FILTERS;

  /** Critère de la requête en cours : tout changement relance le chargement (voir le constructeur). */
  readonly query = signal<{ status: StatusFilter }>({ status: 'ALL' });
  readonly orders = signal<PurchaseOrderSummary[]>([]);
  readonly loading = signal(false);
  /** Message affiché à la place du tableau si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);
  readonly generating = signal(false);

  constructor() {
    // switchMap annule la requête précédente encore en cours : une réponse lente
    // à un ancien filtre ne peut donc pas écraser le résultat du plus récent.
    toObservable(this.query)
      .pipe(
        tap(() => this.startLoading()),
        switchMap((query) =>
          this.orderService.getAll(query.status === 'ALL' ? null : query.status).pipe(
            catchError((error: unknown) => {
              this.loadError.set(getErrorMessage(error));
              return of([]);
            }),
          ),
        ),
        // Désabonnement automatique quand on quitte la page.
        takeUntilDestroyed(),
      )
      .subscribe((orders) => {
        this.orders.set(orders);
        this.loading.set(false);
      });
  }

  /** Recharge avec le même filtre : un nouvel objet suffit à relancer la requête. */
  reload(): void {
    this.query.update((query) => ({ ...query }));
  }

  filterByStatus(status: StatusFilter): void {
    this.query.set({ status });
  }

  statusLabel(status: PurchaseOrderStatus): string {
    return PURCHASE_ORDER_STATUS_LABELS[status];
  }

  statusBadgeClass(status: PurchaseOrderStatus): string {
    return PURCHASE_ORDER_STATUS_BADGES[status];
  }

  openOrder(order: PurchaseOrderSummary): void {
    this.router.navigate(['/orders', order.id]);
  }

  generateProposals(): void {
    this.generating.set(true);
    this.orderService.generateProposals().subscribe({
      next: (result) => {
        this.generating.set(false);
        this.toast.success(proposalResultMessage(result));
        // Les propositions sont des brouillons : on les affiche directement s'il y en a.
        if (result.createdLineCount > 0) {
          this.filterByStatus('DRAFT');
        } else {
          this.reload();
        }
      },
      error: (error: unknown) => {
        this.generating.set(false);
        this.toast.error(error);
      },
    });
  }

  /** Le brouillon créé s'ouvre directement : l'étape suivante est d'y ajouter des lignes. */
  openCreate(): void {
    openNewOrderDialog(this.dialog).subscribe((order) => {
      if (order) {
        this.toast.success(`Bon ${order.reference} créé en brouillon.`);
        this.openOrder(order);
      }
    });
  }

  private startLoading(): void {
    this.loadError.set(null);
    this.loading.set(true);
  }
}
