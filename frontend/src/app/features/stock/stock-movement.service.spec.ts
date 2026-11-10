import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { StockMovementService } from './stock-movement.service';

/** Vérifie que seuls les filtres renseignés sont transmis au serveur, avec la pagination. */
describe('StockMovementService', () => {
  let service: StockMovementService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(StockMovementService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it("n'envoie que la pagination quand aucun filtre n'est choisi", () => {
    service.getPage({ productId: null, type: null, page: 0, size: 20 }).subscribe();
    const request = http.expectOne((req) => req.url === '/api/stock-movements');
    const params = request.request.params;
    expect(params.get('page')).toBe('0');
    expect(params.get('size')).toBe('20');
    expect(params.has('productId')).toBe(false);
    expect(params.has('type')).toBe(false);
    request.flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
  });

  it('envoie le produit et le type quand ils sont filtrés', () => {
    service.getPage({ productId: 7, type: 'OUT', page: 2, size: 50 }).subscribe();
    const request = http.expectOne((req) => req.url === '/api/stock-movements');
    expect(request.request.params.get('productId')).toBe('7');
    expect(request.request.params.get('type')).toBe('OUT');
    expect(request.request.params.get('page')).toBe('2');
    request.flush({ content: [], page: 2, size: 50, totalElements: 0, totalPages: 0 });
  });
});
