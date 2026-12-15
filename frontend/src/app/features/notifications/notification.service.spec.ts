import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { NotificationService } from './notification.service';

/** Vérifie les paramètres de la liste paginée et les verbes des actions. */
describe('NotificationService', () => {
  let service: NotificationService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(NotificationService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('envoie le filtre « non lues » et la pagination', () => {
    service.getPage({ unreadOnly: true, page: 1, size: 20 }).subscribe();
    const request = http.expectOne((req) => req.url === '/api/notifications');
    expect(request.request.params.get('unreadOnly')).toBe('true');
    expect(request.request.params.get('page')).toBe('1');
    expect(request.request.params.get('size')).toBe('20');
    request.flush({ content: [], page: 1, size: 20, totalElements: 0, totalPages: 0 });
  });

  it('lance la vérification avec POST, sans corps', () => {
    service.check().subscribe();
    const request = http.expectOne('/api/notifications/check');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toBeNull();
    request.flush({ created: 0 });
  });
});
