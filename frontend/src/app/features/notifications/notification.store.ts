import { inject, Injectable, signal } from '@angular/core';
import { map, Observable, of, switchMap, tap } from 'rxjs';

import { AppNotification, NotificationCheckResult } from '../../shared/models/notification';
import { NotificationService } from './notification.service';

/**
 * État partagé des notifications : la cloche de la barre du haut, la page « Notifications » et le tableau
 * de bord lisent les mêmes signaux, ils ne peuvent donc pas se contredire.
 * Les notifications sont communes à tous les utilisateurs : après chaque action, le compteur est relu
 * auprès du serveur plutôt qu'ajusté localement (un collègue a pu en lire entre-temps), et `changes`
 * prévient la page qu'elle doit se recharger.
 */
@Injectable({ providedIn: 'root' })
export class NotificationStore {
  private readonly notificationService = inject(NotificationService);

  private readonly count = signal(0);
  private readonly changeCount = signal(0);
  /** Faux tant que le serveur n'a jamais répondu : la toute première lecture n'est pas un « changement ». */
  private hasServerCount = false;

  /** Nombre de notifications non lues, affiché dans la pastille de la cloche. */
  readonly unreadCount = this.count.asReadonly();
  /**
   * Augmente à chaque modification (lecture, vérification, compteur différent au rafraîchissement
   * périodique) : la page « Notifications » s'y abonne pour se recharger.
   */
  readonly changes = this.changeCount.asReadonly();

  /**
   * Relit le compteur auprès du serveur (au chargement, périodiquement par la cloche, après chaque action).
   * S'il a changé, des notifications ont été créées ou lues ailleurs : on prévient la page pour que sa liste
   * suive le compteur. Pas de boucle possible : recharger la page ne relit pas le compteur.
   */
  refreshUnreadCount(): Observable<number> {
    return this.notificationService.getUnreadCount().pipe(
      map((response) => response.count),
      tap((count) => {
        const changed = this.hasServerCount && count !== this.count();
        this.hasServerCount = true;
        this.count.set(count);
        if (changed) {
          this.notifyChange();
        }
      }),
    );
  }

  /** Une réponse du serveur qui contient déjà le compteur (tableau de bord, liste des non lues) suffit à le corriger. */
  setUnreadCount(count: number): void {
    this.count.set(count);
  }

  /** Une notification déjà lue n'est pas renvoyée au serveur : rien ne changerait. */
  markAsRead(notification: AppNotification): Observable<AppNotification> {
    if (notification.read) {
      return of(notification);
    }
    return this.notificationService
      .markAsRead(notification.id)
      .pipe(switchMap((updated) => this.refreshAfterChange(updated)));
  }

  /** Renvoie le nombre de notifications que cette action a marquées comme lues. */
  markAllAsRead(): Observable<number> {
    return this.notificationService.markAllAsRead().pipe(
      map((response) => response.count),
      switchMap((count) => this.refreshAfterChange(count)),
    );
  }

  /** Renvoie le nombre d'alertes créées par la vérification. */
  check(): Observable<NotificationCheckResult> {
    return this.notificationService
      .check()
      .pipe(switchMap((result) => this.refreshAfterChange(result)));
  }

  /**
   * Après une action : relit le compteur, prévient la page, puis rend le résultat de l'action.
   * La page est prévenue même si le compteur n'a pas bougé (ex. notification déjà lue par un collègue) :
   * l'aspect de la ligne, lui, a changé. Les deux signaux changent dans le même tour : un seul rechargement.
   */
  private refreshAfterChange<T>(result: T): Observable<T> {
    return this.refreshUnreadCount().pipe(
      tap(() => this.notifyChange()),
      map(() => result),
    );
  }

  private notifyChange(): void {
    this.changeCount.update((value) => value + 1);
  }
}
