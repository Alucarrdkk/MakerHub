import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';

import { getErrorMessage } from '../../shared/models/api-error';
import { PurchaseOrderService } from './purchase-order.service';

/** Filtre par statut, actions sur les lignes, réception, solde et téléchargement du PDF (nom de fichier et erreurs). */
describe('PurchaseOrderService', () => {
  let service: PurchaseOrderService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(PurchaseOrderService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it("n'envoie le statut que s'il est filtré", () => {
    service.getAll(null).subscribe();
    const all = http.expectOne((req) => req.url === '/api/purchase-orders');
    expect(all.request.params.has('status')).toBe(false);
    all.flush([]);

    service.getAll('DRAFT').subscribe();
    const drafts = http.expectOne((req) => req.url === '/api/purchase-orders');
    expect(drafts.request.params.get('status')).toBe('DRAFT');
    drafts.flush([]);
  });

  it('modifie la quantité d’une ligne avec PUT sur la ligne du bon', () => {
    service.updateLine(3, 8, { quantity: 40 }).subscribe();
    const request = http.expectOne('/api/purchase-orders/3/lines/8');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ quantity: 40 });
    request.flush({});
  });

  it('envoie la réception avec POST sur le bon', () => {
    const body = { lines: [{ lineId: 8, quantity: 5 }] };
    service.receive(3, body).subscribe();
    const request = http.expectOne('/api/purchase-orders/3/receptions');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(body);
    request.flush({});
  });

  it('solde le bon avec POST, sans corps', () => {
    service.close(3).subscribe();
    const request = http.expectOne('/api/purchase-orders/3/close');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toBeNull();
    request.flush({});
  });

  it('reprend le nom du PDF annoncé par le serveur', async () => {
    const pdf = firstValueFrom(service.getPdf(3, 'secours.pdf'));
    const request = http.expectOne('/api/purchase-orders/3/pdf');
    expect(request.request.responseType).toBe('blob');
    request.flush(new Blob(['%PDF']), {
      headers: { 'Content-Disposition': 'attachment; filename="BC-2026-0001.pdf"' },
    });

    expect((await pdf).fileName).toBe('BC-2026-0001.pdf');
  });

  it('rend lisible le message d’erreur du backend reçu sous forme de Blob', async () => {
    const pdf = firstValueFrom(service.getPdf(3, 'BC.pdf'));
    const body = { status: 409, message: 'Un brouillon ne peut pas être exporté.', fieldErrors: null };
    http
      .expectOne('/api/purchase-orders/3/pdf')
      .flush(new Blob([JSON.stringify(body)]), { status: 409, statusText: 'Conflict' });

    const error = await pdf.catch((e: unknown) => e);
    expect(error).toBeInstanceOf(HttpErrorResponse);
    expect(getErrorMessage(error)).toBe('Un brouillon ne peut pas être exporté.');
  });
});
