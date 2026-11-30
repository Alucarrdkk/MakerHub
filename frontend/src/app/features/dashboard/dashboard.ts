import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { StockoutEstimate } from '../../shared/components/stockout-estimate/stockout-estimate';
import { getErrorMessage } from '../../shared/models/api-error';
import {
  CounterCard,
  counterCardsFor,
  counterClass,
  DashboardOverview,
} from '../../shared/models/dashboard';
import {
  FORECAST_STATUS_BADGES,
  FORECAST_STATUS_LABELS,
  ForecastStatus,
} from '../../shared/models/forecast';
import {
  daysLate,
  daysLateLabel,
  PURCHASE_ORDER_STATUS_BADGES,
  PURCHASE_ORDER_STATUS_LABELS,
  PurchaseOrderStatus,
  PurchaseOrderSummary,
} from '../../shared/models/purchase-order';
import { NotificationStore } from '../notifications/notification.store';
import { DashboardService } from './dashboard.service';

/** Au-delà, la liste des commandes en cours déborderait de l'écran : le reste est sur la page des bons. */
const MAX_ORDERS_SHOWN = 6;

/**
 * Tableau de bord (deux rôles), première page après la connexion : ce qui demande une action aujourd'hui.
 * Compteurs cliquables vers l'écran concerné, produits à traiter (du plus urgent au moins urgent), livraisons en retard et commandes
 * en cours. Tout est calculé par le backend en une requête ; la page ne fait que l'afficher.
 */
@Component({
  selector: 'app-dashboard',
  imports: [
    DatePipe,
    DecimalPipe,
    MatButtonModule,
    MatIconModule,
    RouterLink,
    EmptyState,
    ErrorState,
    LoadingState,
    PageHeader,
    StockoutEstimate,
  ],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Dashboard {
  private readonly dashboardService = inject(DashboardService);
  private readonly notificationStore = inject(NotificationStore);

  readonly user = inject(AuthService).currentUser;
  readonly today = new Date();
  /** Cartes adaptées au rôle : « Bons à approuver » est mise en évidence pour le responsable. */
  readonly counterCards = computed(() => counterCardsFor(this.user()?.role));

  readonly overview = signal<DashboardOverview | null>(null);
  readonly loading = signal(false);
  /** Message affiché à la place du contenu si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);

  readonly visibleOrders = computed(
    () => this.overview()?.ordersInProgress.slice(0, MAX_ORDERS_SHOWN) ?? [],
  );
  readonly hiddenOrderCount = computed(
    () => (this.overview()?.ordersInProgress.length ?? 0) - this.visibleOrders().length,
  );

  constructor() {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.dashboardService.getOverview().subscribe({
      next: (overview) => {
        this.overview.set(overview);
        this.loading.set(false);
        // La réponse contient aussi le nombre de non lues : la cloche se met à jour sans requête de plus.
        this.notificationStore.setUnreadCount(overview.counters.unreadNotifications);
      },
      error: (error: unknown) => {
        this.overview.set(null);
        this.loading.set(false);
        this.loadError.set(getErrorMessage(error));
      },
    });
  }

  counterClass(card: CounterCard, value: number): string {
    return counterClass(card, value);
  }

  forecastStatusLabel(status: ForecastStatus): string {
    return FORECAST_STATUS_LABELS[status];
  }

  forecastStatusBadge(status: ForecastStatus): string {
    return FORECAST_STATUS_BADGES[status];
  }

  orderStatusLabel(status: PurchaseOrderStatus): string {
    return PURCHASE_ORDER_STATUS_LABELS[status];
  }

  orderStatusBadge(status: PurchaseOrderStatus): string {
    return PURCHASE_ORDER_STATUS_BADGES[status];
  }

  /** Un bon en retard a toujours une date prévue (fixée à la validation) ; la garde ne sert qu'au typage. */
  lateLabel(order: PurchaseOrderSummary): string {
    return order.expectedDeliveryDate
      ? daysLateLabel(daysLate(order.expectedDeliveryDate))
      : 'En retard';
  }
}
