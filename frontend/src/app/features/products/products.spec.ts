import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { Product } from '../../shared/models/product';
import { Products } from './products';

const product: Product = {
  id: 7,
  sku: 'BOI-PEU-3MM',
  name: 'Peuplier 3 mm',
  unit: 'panneau',
  currentStock: 40,
  minThreshold: 20,
  packSize: 10,
  unitPrice: 3.2,
  vatRate: 6,
  leadTimeDays: 4,
  supplierId: 5,
  supplierName: 'Matériaux Laser Wallonie',
  belowThreshold: false,
};

/** Liste des produits : le taux de TVA de chaque produit est affiché à côté de son prix HTVA. */
describe('Products', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [Products],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('affiche une colonne « TVA » avec le taux du produit', () => {
    const fixture = TestBed.createComponent(Products);
    TestBed.tick();
    http.expectOne('/api/products').flush([product]);
    TestBed.tick();

    const page = fixture.nativeElement as HTMLElement;
    const headers = Array.from(page.querySelectorAll('th')).map((th) => th.textContent?.trim());
    expect(headers).toContain('TVA');
    // \s couvre l'espace insécable placé entre le nombre et « % ».
    const cells = Array.from(page.querySelectorAll('td')).map((td) =>
      td.textContent?.replace(/\s/g, ' ').trim(),
    );
    expect(cells).toContain('6 %');
  });

  it('affiche une colonne « Délai » avec le délai de livraison du produit', () => {
    const fixture = TestBed.createComponent(Products);
    TestBed.tick();
    http.expectOne('/api/products').flush([product]);
    TestBed.tick();

    const page = fixture.nativeElement as HTMLElement;
    const headers = Array.from(page.querySelectorAll('th')).map((th) => th.textContent?.trim());
    expect(headers).toContain('Délai');
    const cells = Array.from(page.querySelectorAll('td')).map((td) =>
      td.textContent?.replace(/\s/g, ' ').trim(),
    );
    expect(cells).toContain('4 j');
  });
});
