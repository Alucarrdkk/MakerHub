import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { RouterLink } from '@angular/router';
import { catchError, of, switchMap, tap } from 'rxjs';

import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import {
  AppNotification,
  checkResultMessage,
  NOTIFICATION_TYPE_ICONS,
  NOTIFICATION_TYPE_LABELS,
  NotificationFilter,
  notificationLink,
  notificationLinkLabel,
} from '../../shared/models/notification';
import { Page } from '../../shared/models/page';
import { ToastService } from '../../shared/services/toast.service';
import { NotificationService } from './notification.service';
import { NotificationStore } from './notification.store';

const DEFAULT_PAGE_SIZE = 20;

/** Page affichée quand le chargement a échoué : le tableau se vide et le message d'erreur prend sa place. */
const EMPTY_PAGE: Page<AppNotification> = {
  content: [],
  page: 0,
  size: DEFAULT_PAGE_SIZE,
  totalElements: 0,
  totalPages: 0,
};

/**
 * Page « Notifications » (deux rôles) : historique paginé par le serveur des alertes métier (seuil atteint,
 * rupture prévue, livraison en retard), filtrable « Non lues / Toutes », avec lecture, lecture de toutes,
 * et vérification à la demande. Les actions passent par NotificationStore : la cloche suit donc aussitôt.
 */
@Component({
  selector: 'app-notifications',
  imports: [
    DatePipe,
    RouterLink,
    MatButtonModule,
    MatButtonToggleModule,
    MatIconModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatTableModule,
    MatTooltipModule,
    EmptyState,
    ErrorState,
    LoadingState,
    PageHeader,
  ],
  templateUrl: './notifications.html',
  styleUrl: './notifications.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Notifications {
  private readonly notificationService = inject(NotificationService);
  private readonly store = inject(NotificationStore);
  private readonly toast = inject(ToastService);

  /** Ordre des colonnes affichées par mat-table. */
  readonly columns = ['type', 'message', 'createdAt', 'actions'];
  readonly pageSizeOptions = [10, 20, 50];

  /** « Toutes » par défaut : on arrive ici depuis « Voir toutes les notifications » de la cloche. */
  readonly query = signal<NotificationFilter>({
    unreadOnly: false,
    page: 0,
    size: DEFAULT_PAGE_SIZE,
  });
  readonly unreadCount = this.store.unreadCount;

  readonly notifications = signal<AppNotification[]>([]);
  readonly totalElements = signal(0);
  readonly loading = signal(false);
  /** Message affiché à la place du tableau si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);
  readonly checking = signal(false);

  /**
   * Ce qui déclenche un chargement : les critères de la page, mais aussi toute action faite ailleurs
   * (ex. « Tout marquer comme lu » depuis la cloche), signalée par `changes`. Un nouvel objet à chaque fois,
   * sinon un simple changement de `changes` ne serait pas vu comme un changement de valeur.
   */
  private readonly request = computed(() => ({
    filter: this.query(),
    change: this.store.changes(),
  }));

  constructor() {
    // switchMap annule la requête précédente encore en cours : une réponse lente
    // à d'anciens critères ne peut donc pas écraser le résultat des plus récents.
    toObservable(this.request)
      .pipe(
        tap(() => this.startLoading()),
        switchMap(({ filter }) =>
          this.notificationService.getPage(filter).pipe(
            catchError((error: unknown) => {
              this.loadError.set(getErrorMessage(error));
              return of(EMPTY_PAGE);
            }),
          ),
        ),
        // Désabonnement automatique quand on quitte la page.
        takeUntilDestroyed(),
      )
      .subscribe((page) => this.showPage(page));
  }

  /** Recharge avec les mêmes critères : un nouvel objet suffit à relancer la requête. */
  reload(): void {
    this.query.update((query) => ({ ...query }));
  }

  /** Changer de filtre revient à la première page : l'ancienne page n'existe peut-être plus. */
  filterUnread(unreadOnly: boolean): void {
    this.query.update((query) => ({ ...query, unreadOnly, page: 0 }));
  }

  onPage(event: PageEvent): void {
    this.query.update((query) => ({ ...query, page: event.pageIndex, size: event.pageSize }));
  }

  /** Pas de message de confirmation : la ligne qui change d'aspect (ou disparaît du filtre) suffit. */
  markAsRead(notification: AppNotification): void {
    this.store
      .markAsRead(notification)
      .subscribe({ error: (error: unknown) => this.toast.error(error) });
  }

  markAllAsRead(): void {
    this.store.markAllAsRead().subscribe({
      next: () => this.toast.success('Toutes les notifications sont marquées comme lues.'),
      error: (error: unknown) => this.toast.error(error),
    });
  }

  check(): void {
    this.checking.set(true);
    this.store.check().subscribe({
      next: (result) => {
        this.checking.set(false);
        this.toast.success(checkResultMessage(result));
      },
      error: (error: unknown) => {
        this.checking.set(false);
        this.toast.error(error);
      },
    });
  }

  typeIcon(notification: AppNotification): string {
    return NOTIFICATION_TYPE_ICONS[notification.type];
  }

  typeLabel(notification: AppNotification): string {
    return NOTIFICATION_TYPE_LABELS[notification.type];
  }

  link(notification: AppNotification): string[] | null {
    return notificationLink(notification);
  }

  linkLabel(notification: AppNotification): string {
    return notificationLinkLabel(notification);
  }

  private showPage(page: Page<AppNotification>): void {
    // Après une lecture avec le filtre « Non lues », la dernière page peut s'être vidée : on recule d'une page.
    const current = this.query();
    if (page.content.length === 0 && current.page > 0 && !this.loadError()) {
      this.query.set({ ...current, page: current.page - 1 });
      return;
    }
    this.notifications.set(page.content);
    this.totalElements.set(page.totalElements);
    this.loading.set(false);
  }

  private startLoading(): void {
    this.loadError.set(null);
    this.loading.set(true);
  }
}
