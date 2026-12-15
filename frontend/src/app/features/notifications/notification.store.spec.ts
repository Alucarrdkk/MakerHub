import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { AppNotification } from '../../shared/models/notification';
import { NotificationStore } from './notification.store';

/** Notification minimale pour les tests : seuls l'identifiant et l'état lu / non lu comptent ici. */
function notification(id: number, read: boolean): AppNotification {
  return { id, read } as AppNotification;
}

/** Compteur de non lues partagé : relu auprès du serveur après chaque action, notifications communes à tous. */
describe('NotificationStore', () => {
  let store: NotificationStore;
  let http: HttpTestingController;

  /** Répond à la relecture du compteur qui suit chaque action. */
  function flushUnreadCount(count: number): void {
    http.expectOne('/api/notifications/unread-count').flush({ count });
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    store = TestBed.inject(NotificationStore);
    http = TestBed.inject(HttpTestingController);
    store.setUnreadCount(3);
  });

  afterEach(() => http.verify());

  it('relit le compteur auprès du serveur', () => {
    store.refreshUnreadCount().subscribe();
    flushUnreadCount(7);

    expect(store.unreadCount()).toBe(7);
  });

  it('prévient la page quand le rafraîchissement trouve un autre compteur, pas quand il est identique', () => {
    store.refreshUnreadCount().subscribe();
    flushUnreadCount(3);
    const changesBefore = store.changes();

    store.refreshUnreadCount().subscribe();
    flushUnreadCount(3);
    expect(store.changes()).toBe(changesBefore);

    store.refreshUnreadCount().subscribe();
    flushUnreadCount(4);
    expect(store.changes()).toBe(changesBefore + 1);
  });

  it('relit le compteur après une lecture, sans le décrémenter localement', () => {
    const changesBefore = store.changes();
    store.markAsRead(notification(5, false)).subscribe();
    const request = http.expectOne('/api/notifications/5/read');
    expect(request.request.method).toBe('POST');
    request.flush(notification(5, true));
    // Un collègue en a lu une autre entre-temps : c'est la valeur du serveur qui compte.
    flushUnreadCount(1);

    expect(store.unreadCount()).toBe(1);
    expect(store.changes()).toBeGreaterThan(changesBefore);
  });

  it('ne rappelle pas le serveur pour une notification déjà lue', () => {
    store.markAsRead(notification(5, true)).subscribe();

    http.expectNone('/api/notifications/5/read');
    http.expectNone('/api/notifications/unread-count');
    expect(store.unreadCount()).toBe(3);
  });

  it('relit le compteur après « Tout marquer comme lu » et rend le nombre de notifications lues', () => {
    let marked: number | undefined;
    store.markAllAsRead().subscribe((count) => (marked = count));
    http.expectOne('/api/notifications/read-all').flush({ count: 3 });
    // Une alerte a pu être créée entre les deux requêtes : elle reste comptée.
    flushUnreadCount(1);

    expect(marked).toBe(3);
    expect(store.unreadCount()).toBe(1);
  });

  it('relit le compteur après une vérification et rend le nombre d’alertes créées', () => {
    let created: number | undefined;
    store.check().subscribe((result) => (created = result.created));
    http.expectOne('/api/notifications/check').flush({ created: 2 });
    flushUnreadCount(5);

    expect(created).toBe(2);
    expect(store.unreadCount()).toBe(5);
  });

  it('laisse le compteur intact si la lecture échoue', () => {
    store.markAsRead(notification(5, false)).subscribe({ error: () => undefined });
    http.expectOne('/api/notifications/5/read').flush(null, { status: 500, statusText: 'Erreur' });

    http.expectNone('/api/notifications/unread-count');
    expect(store.unreadCount()).toBe(3);
  });
});
