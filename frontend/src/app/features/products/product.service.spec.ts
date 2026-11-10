import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { ProductService } from './product.service';

/** Vérifie que la recherche n'est transmise au serveur que lorsqu'elle contient du texte. */
describe('ProductService', () => {
  let service: ProductService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(ProductService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('appelle /api/products sans paramètre si la recherche est vide', () => {
    service.getAll('   ').subscribe();
    const request = http.expectOne('/api/products');
    expect(request.request.params.has('search')).toBe(false);
    request.flush([]);
  });

  it('envoie la recherche nettoyée des espaces', () => {
    service.getAll('  vis ').subscribe();
    const request = http.expectOne((req) => req.url === '/api/products');
    expect(request.request.params.get('search')).toBe('vis');
    request.flush([]);
  });
});
