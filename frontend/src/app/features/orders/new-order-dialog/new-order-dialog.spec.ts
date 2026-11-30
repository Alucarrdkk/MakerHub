import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialogRef } from '@angular/material/dialog';
import { provideRouter } from '@angular/router';

import { PurchaseOrderDetail } from '../../../shared/models/purchase-order';
import { NewOrderDialog } from './new-order-dialog';

const ORDERS_URL = '/api/purchase-orders';

/** Dialogue « Nouveau bon » : refus d'un second bon en préparation pour le même fournisseur (409). */
describe('NewOrderDialog', () => {
  let fixture: ComponentFixture<NewOrderDialog>;
  let http: HttpTestingController;
  let closedWith: (PurchaseOrderDetail | undefined)[];

  beforeEach(() => {
    closedWith = [];
    TestBed.configureTestingModule({
      imports: [NewOrderDialog],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: MatDialogRef,
          useValue: {
            disableClose: false,
            close: (result?: PurchaseOrderDetail) => closedWith.push(result),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(NewOrderDialog);
    TestBed.tick();
    http
      .expectOne('/api/suppliers')
      .flush([
        { id: 5, name: 'Matériaux Laser Wallonie', email: null, phone: null, leadTimeDays: 5 },
      ]);
  });

  afterEach(() => http.verify());

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('reste ouvert avec le message du serveur et propose d’ouvrir le bon existant', () => {
    const dialog = fixture.componentInstance;
    dialog.form.controls.supplierId.setValue(5);
    dialog.save();
    http.expectOne(ORDERS_URL).flush(
      {
        status: 409,
        message: 'Le fournisseur a déjà un bon en préparation (BC-2026-0412).',
        fieldErrors: null,
      },
      { status: 409, statusText: 'Conflict' },
    );

    // Recherche du bon existant par nom de fournisseur, puis contrôle exact de l'identifiant.
    const search = http.expectOne((req) => req.url === ORDERS_URL && req.method === 'GET');
    expect(search.request.params.get('search')).toBe('Matériaux Laser Wallonie');
    search.flush({
      content: [{ id: 412, reference: 'BC-2026-0412', supplierId: 5, status: 'PENDING_APPROVAL' }],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    });
    TestBed.tick();

    expect(closedWith).toEqual([]);
    expect(element().textContent).toContain('déjà un bon en préparation');
    const link = element().querySelector('a[href="/orders/412"]');
    expect(link?.textContent).toContain('Ouvrir le bon existant (BC-2026-0412)');
  });

  it('n’affiche pas de lien pour une autre erreur', () => {
    const dialog = fixture.componentInstance;
    dialog.form.controls.supplierId.setValue(5);
    dialog.save();
    http
      .expectOne(ORDERS_URL)
      .flush(
        { status: 404, message: 'Fournisseur introuvable (id 5)', fieldErrors: null },
        { status: 404, statusText: 'Not Found' },
      );
    TestBed.tick();

    expect(element().textContent).toContain('Fournisseur introuvable');
    expect(element().querySelector('a')).toBeNull();
  });
});
