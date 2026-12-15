import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';

import { getErrorMessage } from '../../shared/models/api-error';
import { PurchaseOrderService } from './purchase-order.service';

/** Liste paginée (statut, recherche), actions sur les lignes, circuit d'approbation, réception, solde et téléchargement du PDF (nom de fichier et erreurs). */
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

  const emptyPage = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };

  it("envoie toujours la page et la taille, mais ni statut ni recherche s'ils sont vides", () => {
    service.getPage({ status: null, search: '   ', page: 2, size: 50 }).subscribe();
    const request = http.expectOne((req) => req.url === '/api/purchase-orders');
    expect(request.request.params.get('page')).toBe('2');
    expect(request.request.params.get('size')).toBe('50');
    expect(request.request.params.has('status')).toBe(false);
    expect(request.request.params.has('search')).toBe(false);
    request.flush(emptyPage);
  });

  it('envoie le statut et la recherche (sans espaces autour) quand ils sont renseignés', () => {
    service.getPage({ status: 'RECEIVED', search: ' laser ', page: 0, size: 20 }).subscribe();
    const request = http.expectOne((req) => req.url === '/api/purchase-orders');
    expect(request.request.params.get('status')).toBe('RECEIVED');
    expect(request.request.params.get('search')).toBe('laser');
    request.flush(emptyPage);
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

  it('soumet, retire et approuve un bon avec POST, sans corps', () => {
    service.submit(3).subscribe();
    service.withdraw(3).subscribe();
    service.approve(3).subscribe();
    for (const action of ['submit', 'withdraw', 'approve']) {
      const request = http.expectOne(`/api/purchase-orders/3/${action}`);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toBeNull();
      request.flush({});
    }
  });

  it('refuse un bon avec POST et le motif dans le corps', () => {
    service.reject(3, { reason: 'Quantité trop élevée.' }).subscribe();
    const request = http.expectOne('/api/purchase-orders/3/reject');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ reason: 'Quantité trop élevée.' });
    request.flush({});
  });

  it('demande la liste des bons à approuver avec le filtre de statut', () => {
    service.getPage({ status: 'PENDING_APPROVAL', search: '', page: 0, size: 20 }).subscribe();
    const request = http.expectOne((req) => req.url === '/api/purchase-orders');
    expect(request.request.params.get('status')).toBe('PENDING_APPROVAL');
    request.flush(emptyPage);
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
