import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import {
  AppNotification,
  NotificationCheckResult,
  NotificationCount,
  NotificationFilter,
} from '../../shared/models/notification';
import { Page } from '../../shared/models/page';

const API_URL = '/api/notifications';

/**
 * Accès à l'API des notifications métier (ouverte aux deux rôles, notifications communes à tous).
 * Les composants ne l'appellent pas directement pour les actions de lecture : ils passent par
 * NotificationStore, qui garde le compteur de non lues à jour partout.
 */
@Injectable({ providedIn: 'root' })
export class NotificationService {
  private readonly http = inject(HttpClient);

  /** Une page de notifications, des plus récentes aux plus anciennes (tri fait par le serveur). */
  getPage(filter: NotificationFilter): Observable<Page<AppNotification>> {
    const params = new HttpParams()
      .set('unreadOnly', filter.unreadOnly)
      .set('page', filter.page)
      .set('size', filter.size);
    return this.http.get<Page<AppNotification>>(API_URL, { params });
  }

  getUnreadCount(): Observable<NotificationCount> {
    return this.http.get<NotificationCount>(`${API_URL}/unread-count`);
  }

  markAsRead(id: number): Observable<AppNotification> {
    return this.http.post<AppNotification>(`${API_URL}/${id}/read`, null);
  }

  /** Renvoie le nombre de notifications qui viennent d'être marquées comme lues. */
  markAllAsRead(): Observable<NotificationCount> {
    return this.http.post<NotificationCount>(`${API_URL}/read-all`, null);
  }

  /**
   * Lance tout de suite la vérification que le backend fait aussi à intervalle régulier
   * (ruptures prévues, livraisons en retard) : utile en démonstration, sans attendre le prochain passage.
   */
  check(): Observable<NotificationCheckResult> {
    return this.http.post<NotificationCheckResult>(`${API_URL}/check`, null);
  }
}
