import { CurrencyPipe, DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, debounceTime, filter, map, of, switchMap, tap } from 'rxjs';

import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import { emptyPage } from '../../shared/models/page';
import {
  PURCHASE_ORDER_STATUS_BADGES,
  PURCHASE_ORDER_STATUS_LABELS,
  parseStatusParam,
  proposalResultMessage,
  PurchaseOrderFilter,
  PurchaseOrderStatus,
  PurchaseOrderSummary,
} from '../../shared/models/purchase-order';
import { ToastService } from '../../shared/services/toast.service';
import { openNewOrderDialog } from './new-order-dialog/new-order-dialog';
import { PurchaseOrderService } from './purchase-order.service';

const DEFAULT_PAGE_SIZE = 20;

/** Délai d'attente après la dernière frappe avant d'interroger le serveur. */
const SEARCH_DEBOUNCE_MS = 300;

/** Valeur du filtre de statut : 'ALL' pour « Tous », sinon le statut envoyé au serveur. */
type StatusFilter = PurchaseOrderStatus | 'ALL';

/** Filtres proposés au-dessus du tableau, dans l'ordre du cycle de vie d'un bon. */
const STATUS_FILTERS: { value: StatusFilter; label: string }[] = [
  { value: 'ALL', label: 'Tous' },
  { value: 'DRAFT', label: 'Brouillons' },
  { value: 'PENDING_APPROVAL', label: 'À approuver' },
  { value: 'VALIDATED', label: 'Validés' },
  { value: 'PARTIALLY_RECEIVED', label: 'Reçus partiellement' },
  { value: 'RECEIVED', label: 'Reçus' },
  { value: 'CLOSED', label: 'Soldés' },
  { value: 'CANCELLED', label: 'Annulés' },
];

/**
 * Page « Bons de commande » (deux rôles) : liste paginée par le serveur, filtrable par statut et
 * par recherche (référence ou fournisseur), génération automatique des propositions à partir des
 * prévisions, et création d'un bon à la main.
 * Le filtre de statut peut venir de l'URL (?status=PENDING_APPROVAL) : le compteur « Bons à approuver »
 * du tableau de bord ouvre ainsi directement la liste filtrée.
 * Le travail sur un bon (lignes, validation, approbation, réception, PDF) se fait sur sa page de détail.
 */
@Component({
  selector: 'app-orders',
  imports: [
    CurrencyPipe,
    DatePipe,
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatButtonToggleModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatPaginatorModule,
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
  private readonly route = inject(ActivatedRoute);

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
  readonly pageSizeOptions = [10, 20, 50];

  readonly searchControl = new FormControl('', { nonNullable: true });

  /**
   * Critères de la requête en cours : tout changement relance le chargement (voir le constructeur).
   * Le statut de départ vient de l'URL (une valeur inconnue est ignorée) ; ensuite, URL et filtre
   * restent synchronisés (voir watchStatusInUrl).
   */
  readonly query = signal<PurchaseOrderFilter>({
    status: parseStatusParam(this.route.snapshot.queryParamMap.get('status')),
    search: '',
    page: 0,
    size: DEFAULT_PAGE_SIZE,
  });
  /** Valeur sélectionnée dans les boutons de statut ('ALL' quand aucun statut n'est filtré). */
  readonly selectedStatus = computed<StatusFilter>(() => this.query().status ?? 'ALL');

  readonly orders = signal<PurchaseOrderSummary[]>([]);
  /** Nombre de bons correspondant aux filtres, toutes pages confondues (compteur et paginateur). */
  readonly totalElements = signal(0);
  readonly loading = signal(false);
  /** Message affiché à la place du tableau si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);
  readonly generating = signal(false);

  constructor() {
    this.watchSearch();
    this.watchStatusInUrl();

    // switchMap annule la requête précédente encore en cours : une réponse lente
    // à d'anciens critères ne peut donc pas écraser le résultat des plus récents.
    toObservable(this.query)
      .pipe(
        tap(() => this.startLoading()),
        switchMap((query) =>
          this.orderService.getPage(query).pipe(
            catchError((error: unknown) => {
              this.loadError.set(getErrorMessage(error));
              return of(emptyPage<PurchaseOrderSummary>(query.size));
            }),
          ),
        ),
        // Désabonnement automatique quand on quitte la page.
        takeUntilDestroyed(),
      )
      .subscribe((page) => {
        this.orders.set(page.content);
        this.totalElements.set(page.totalElements);
        this.loading.set(false);
      });
  }

  /** Recharge avec les mêmes critères : un nouvel objet suffit à relancer la requête. */
  reload(): void {
    this.query.update((query) => ({ ...query }));
  }

  filterByStatus(status: StatusFilter): void {
    this.applyStatus(status === 'ALL' ? null : status);
  }

  clearSearch(): void {
    this.searchControl.setValue('');
  }

  onPage(event: PageEvent): void {
    this.query.update((query) => ({ ...query, page: event.pageIndex, size: event.pageSize }));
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
        // Les propositions sont des brouillons : on les affiche directement s'il y en a. La recherche est
        // vidée, sinon elle pourrait masquer les nouveaux brouillons. emitEvent: false évite une seconde
        // requête, déclenchée par le champ après le délai de frappe.
        // Dans les deux cas, retour à la première page, où apparaissent les bons les plus récents.
        if (result.createdLineCount > 0) {
          this.searchControl.setValue('', { emitEvent: false });
          this.applyFilter({ search: '' });
          this.applyStatus('DRAFT');
        } else {
          this.applyFilter({});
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

  /** La recherche n'interroge le serveur qu'après une courte pause dans la frappe. */
  private watchSearch(): void {
    this.searchControl.valueChanges
      .pipe(
        debounceTime(SEARCH_DEBOUNCE_MS),
        map((text) => text.trim()),
        // Pas de nouvel appel si seuls des espaces ont été ajoutés ou si le texte n'a pas changé.
        filter((search) => search !== this.query().search),
        takeUntilDestroyed(),
      )
      .subscribe((search) => this.applyFilter({ search }));
  }

  /**
   * Suit les changements de ?status= dans l'URL : lien du tableau de bord, menu « Bons de commande »
   * (URL sans filtre), boutons Précédent / Suivant. Le filtre n'est appliqué que s'il diffère de celui
   * en cours : pas de seconde requête au démarrage (le statut initial vient déjà de l'URL), et pas de
   * boucle quand c'est la page elle-même qui vient de mettre l'URL à jour (applyStatus).
   */
  private watchStatusInUrl(): void {
    this.route.queryParamMap
      .pipe(
        map((params) => parseStatusParam(params.get('status'))),
        filter((status) => status !== this.query().status),
        takeUntilDestroyed(),
      )
      .subscribe((status) => this.applyFilter({ status }));
  }

  /**
   * Applique un statut choisi dans la page, puis le reporte dans l'URL (lien partageable, rechargement).
   * replaceUrl : changer de filtre n'ajoute pas une entrée à l'historique du navigateur.
   */
  private applyStatus(status: PurchaseOrderStatus | null): void {
    this.applyFilter({ status });
    this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { status },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  /** Changer un filtre revient à la première page : l'ancienne page n'existe peut-être plus. */
  private applyFilter(change: Partial<PurchaseOrderFilter>): void {
    this.query.update((query) => ({ ...query, ...change, page: 0 }));
  }

  private startLoading(): void {
    this.loadError.set(null);
    this.loading.set(true);
  }
}
