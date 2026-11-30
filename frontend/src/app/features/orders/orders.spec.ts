import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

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
