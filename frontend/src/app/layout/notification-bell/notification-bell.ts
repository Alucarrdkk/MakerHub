import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  signal,
  ViewEncapsulation,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatBadgeModule } from '@angular/material/badge';
import { MatButtonModule } from '@angular/material/button';
import { MatDividerModule } from '@angular/material/divider';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { Router, RouterLink } from '@angular/router';
import { catchError, EMPTY, filter, switchMap, timer } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { EmptyState, LoadingState } from '../../shared/components/states/states';
import { NotificationService } from '../../features/notifications/notification.service';
import { NotificationStore } from '../../features/notifications/notification.store';
import {
  AppNotification,
  NOTIFICATION_TYPE_ICONS,
  NOTIFICATION_TYPE_LABELS,
  notificationLink,
} from '../../shared/models/notification';
import { ToastService } from '../../shared/services/toast.service';

/** Le compteur est relu toutes les minutes : les alertes sont créées par le backend, sans prévenir le front. */
const REFRESH_INTERVAL_MS = 60_000;
/** Le menu reste lisible : les plus anciennes se consultent sur la page « Notifications ». */
const LATEST_COUNT = 10;

/**
 * Cloche de la barre du haut : pastille du nombre de notifications non lues et menu des dernières.
 * Le compteur vient de NotificationStore (partagé avec la page et le tableau de bord) ; la liste n'est
 * chargée qu'à l'ouverture du menu, pour que le rafraîchissement périodique reste une requête légère.
 *
 * Encapsulation désactivée : le menu s'affiche dans une surcouche (overlay) hors du composant, ses styles
 * doivent donc être globaux ; ils sont tous préfixés par .notification-menu pour ne rien toucher d'autre.
 */
@Component({
  selector: 'app-notification-bell',
  imports: [
    DatePipe,
    RouterLink,
    EmptyState,
    LoadingState,
    MatBadgeModule,
    MatButtonModule,
    MatDividerModule,
    MatIconModule,
    MatMenuModule,
  ],
  templateUrl: './notification-bell.html',
  styleUrl: './notification-bell.scss',
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotificationBell {
  private readonly notificationService = inject(NotificationService);
  private readonly store = inject(NotificationStore);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);

  readonly unreadCount = this.store.unreadCount;
  /** Au-delà de 99, la pastille déborderait de l'icône. */
  readonly badgeText = computed(() =>
    this.unreadCount() > 99 ? '99+' : String(this.unreadCount()),
  );
  readonly buttonLabel = computed(() => {
    const count = this.unreadCount();
    return count === 0 ? 'Notifications, aucune non lue' : `Notifications, ${count} non lue(s)`;
  });

  readonly latest = signal<AppNotification[]>([]);
  readonly loading = signal(false);
  readonly loadFailed = signal(false);

  constructor() {
    // Une lecture tout de suite, puis toutes les minutes. takeUntilDestroyed arrête le minuteur quand
    // la coquille disparaît (déconnexion) ; le filtre évite un dernier appel pendant la déconnexion.
    // Une erreur (serveur en redémarrage…) est ignorée : la pastille garde sa valeur jusqu'au prochain essai.
    timer(0, REFRESH_INTERVAL_MS)
      .pipe(
        filter(() => this.authService.isLoggedIn()),
        switchMap(() => this.store.refreshUnreadCount().pipe(catchError(() => EMPTY))),
        takeUntilDestroyed(),
      )
      .subscribe();
  }

  /** Appelé à chaque ouverture du menu : on montre toujours l'état le plus récent. */
  loadLatest(): void {
    this.loading.set(true);
    this.loadFailed.set(false);
    this.notificationService.getPage({ unreadOnly: true, page: 0, size: LATEST_COUNT }).subscribe({
      next: (page) => {
        this.latest.set(page.content);
        this.loading.set(false);
        // Le total de la page des non lues est le compteur : on en profite pour corriger la pastille.
        this.store.setUnreadCount(page.totalElements);
      },
      error: () => {
        this.loading.set(false);
        this.loadFailed.set(true);
      },
    });
  }

  /** On mène tout de suite à l'écran concerné ; la lecture est enregistrée en parallèle. */
  open(notification: AppNotification): void {
    this.store
      .markAsRead(notification)
      .subscribe({ error: (error: unknown) => this.toast.error(error) });
    const link = notificationLink(notification);
    if (link) {
      this.router.navigate(link);
    }
  }

  markAllAsRead(): void {
    this.store.markAllAsRead().subscribe({
      next: () => this.toast.success('Toutes les notifications sont marquées comme lues.'),
      error: (error: unknown) => this.toast.error(error),
    });
  }

  typeIcon(notification: AppNotification): string {
    return NOTIFICATION_TYPE_ICONS[notification.type];
  }

  typeLabel(notification: AppNotification): string {
    return NOTIFICATION_TYPE_LABELS[notification.type];
  }
}
