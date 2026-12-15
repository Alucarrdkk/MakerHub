import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { Orders } from './orders';

const LIST_URL = '/api/purchase-orders';
const emptyServerPage = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };

/** Page « Bons de commande » : serveur injoignable et retour aux brouillons après la génération des propositions. */
describe('Orders', () => {
  let fixture: ComponentFixture<Orders>;
  let http: HttpTestingController;

  /** Laisse Angular relancer la requête (toObservable) puis mettre l'affichage à jour. */
  function render(): void {
    TestBed.tick();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [Orders],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(Orders);
    render();
  });

  afterEach(() => http.verify());

  it("affiche l'état d'erreur, sans planter, quand le serveur est injoignable, puis réessaie", () => {
    // Statut 0 : la connexion a été refusée (backend ou conteneur en cours de redémarrage).
    http
      .expectOne((req) => req.url === LIST_URL)
      .error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
    render();

    expect(text()).toContain('Le serveur est injoignable');
    expect(fixture.componentInstance.orders()).toEqual([]);
    expect(fixture.componentInstance.totalElements()).toBe(0);

    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('button'),
    ).find((button) => button.textContent?.includes('Réessayer'));
    retry?.click();
    render();
    http.expectOne((req) => req.url === LIST_URL).flush(emptyServerPage);
  });

  it('après la génération des propositions, vide la recherche et affiche la première page des brouillons', () => {
    const page = fixture.componentInstance;
    http.expectOne((req) => req.url === LIST_URL).flush(emptyServerPage);
    // Situation de départ : une recherche active, sur une page plus loin dans la liste.
    page.searchControl.setValue('BC-2024', { emitEvent: false });
    page.query.set({ status: null, search: 'BC-2024', page: 3, size: 20 });
    render();
    http.expectOne((req) => req.url === LIST_URL).flush(emptyServerPage);

    page.generateProposals();
    http
      .expectOne(`${LIST_URL}/proposals`)
      .flush({ orders: [], createdLineCount: 2 });
    render();

    const reload = http.expectOne((req) => req.url === LIST_URL);
    expect(reload.request.params.get('status')).toBe('DRAFT');
    expect(reload.request.params.get('page')).toBe('0');
    expect(reload.request.params.has('search')).toBe(false);
    expect(page.searchControl.value).toBe('');
    reload.flush(emptyServerPage);
  });
});

/** Filtre « À approuver » et statut lu dans l'URL (lien du compteur du tableau de bord). */
describe('Orders — bons à approuver', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: 'orders', component: Orders }]),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
  });

  afterEach(() => http.verify());

  it('ouvre directement la liste filtrée sur le statut de l’URL', async () => {
    await harness.navigateByUrl('/orders?status=PENDING_APPROVAL', Orders);
    TestBed.tick();

    const request = http.expectOne((req) => req.url === LIST_URL);
    expect(request.request.params.get('status')).toBe('PENDING_APPROVAL');
    request.flush({
      ...emptyServerPage,
      content: [
        {
          id: 412,
          reference: 'BC-2026-0412',
          supplierId: 5,
          supplierName: 'Matériaux Laser Wallonie',
          status: 'PENDING_APPROVAL',
          createdAt: '2026-11-28T08:12:40Z',
          validatedAt: null,
          expectedDeliveryDate: null,
          late: false,
          lineCount: 2,
          totalAmount: 569,
          submittedAt: '2026-11-29T09:05:00Z',
        },
      ],
      totalElements: 1,
      totalPages: 1,
    });
    harness.detectChanges();

    const page = harness.routeNativeElement as HTMLElement;
    const selected = page.querySelector('.mat-button-toggle-checked');
    expect(selected?.textContent).toContain('À approuver');
    expect(page.textContent).toContain('soumis le 29/11');
  });

  it('ignore un statut inconnu dans l’URL', async () => {
    await harness.navigateByUrl('/orders?status=INCONNU', Orders);
    TestBed.tick();

    const request = http.expectOne((req) => req.url === LIST_URL);
    expect(request.request.params.has('status')).toBe(false);
    request.flush(emptyServerPage);
  });

  it('retire le filtre quand l’URL n’en a plus (clic sur « Bons de commande » dans le menu)', async () => {
    const page = await harness.navigateByUrl('/orders?status=PENDING_APPROVAL', Orders);
    TestBed.tick();
    http.expectOne((req) => req.url === LIST_URL).flush(emptyServerPage);
    // Situation de départ : une page plus loin dans la liste filtrée.
    page.onPage({ pageIndex: 2, pageSize: 20, length: 100 });
    TestBed.tick();
    http.expectOne((req) => req.url === LIST_URL).flush(emptyServerPage);

    await harness.navigateByUrl('/orders');
    TestBed.tick();

    const reload = http.expectOne((req) => req.url === LIST_URL);
    expect(reload.request.params.has('status')).toBe(false);
    expect(reload.request.params.get('page')).toBe('0');
    reload.flush(emptyServerPage);
  });

  it('reporte le filtre choisi dans l’URL, sans seconde requête', async () => {
    const page = await harness.navigateByUrl('/orders', Orders);
    TestBed.tick();
    http.expectOne((req) => req.url === LIST_URL).flush(emptyServerPage);

    page.filterByStatus('PENDING_APPROVAL');
    await harness.fixture.whenStable();
    TestBed.tick();

    expect(TestBed.inject(Router).url).toBe('/orders?status=PENDING_APPROVAL');
    // Une seule requête : la mise à jour de l'URL ne relance pas le chargement (http.verify le contrôle).
    const request = http.expectOne((req) => req.url === LIST_URL);
    expect(request.request.params.get('status')).toBe('PENDING_APPROVAL');
    request.flush(emptyServerPage);
  });
});
