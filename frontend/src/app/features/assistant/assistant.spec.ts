import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { PurchaseOrderSummary } from '../../shared/models/purchase-order';
import { Assistant } from './assistant';

const STATUS_URL = '/api/assistant/status';
const CHAT_URL = '/api/assistant/chat';

/** Page « Assistant IA » : assistant non configuré, brouillon préparé par l'IA, envoi au clavier. */
describe('Assistant', () => {
  let fixture: ComponentFixture<Assistant>;
  let http: HttpTestingController;

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function render(): void {
    TestBed.tick();
  }

  function openPage(configured: boolean): void {
    http
      .expectOne(STATUS_URL)
      .flush({ configured, provider: 'anthropic', model: 'claude-opus-5-5' });
    render();
  }

  function pressEnter(shiftKey: boolean): void {
    const field = element().querySelector('textarea') as HTMLTextAreaElement;
    field.value = 'Quels produits commander ?';
    field.dispatchEvent(new Event('input'));
    field.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', shiftKey }));
    render();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [Assistant],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: AuthService, useValue: { currentUser: signal(null) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(Assistant);
    render();
  });

  afterEach(() => http.verify());

  it('explique comment activer l’assistant et masque la saisie s’il n’est pas configuré', () => {
    openPage(false);

    expect(element().textContent).toContain('fichier .env');
    expect(element().querySelector('textarea')).toBeNull();
  });

  it('envoie avec Entrée, pas avec Maj+Entrée', () => {
    openPage(true);

    pressEnter(true);
    http.expectNone(CHAT_URL);

    pressEnter(false);
    http.expectOne(CHAT_URL).flush({ reply: 'Ok', draftOrders: [], sources: [], truncated: false });
  });

  it('annonce l’attente puis la réponse dans la zone aria-live permanente', () => {
    openPage(true);
    const liveRegion = () => element().querySelector('[aria-live="polite"]')?.textContent?.trim();

    pressEnter(false);
    expect(liveRegion()).toBe("L'assistant consulte les données…");

    http
      .expectOne(CHAT_URL)
      .flush({ reply: '**Rien** à commander.', draftOrders: [], sources: [], truncated: false });
    render();
    expect(liveRegion()).toBe("Réponse de l'assistant : Rien à commander.");
  });

  it('affiche le lien vers le brouillon créé par l’IA et rappelle qu’il reste à valider', () => {
    openPage(true);
    pressEnter(false);
    const draft = { id: 412, reference: 'BC-2026-0412', status: 'DRAFT' } as PurchaseOrderSummary;
    http.expectOne(CHAT_URL).flush({
      reply: 'Le brouillon est prêt.',
      draftOrders: [draft],
      sources: ['Préparation d’un brouillon'],
      truncated: false,
    });
    render();

    const link = element().querySelector('a[href="/orders/412"]');
    expect(link?.textContent).toContain('Ouvrir le brouillon BC-2026-0412');
    expect(element().textContent).toContain('Brouillon à vérifier et valider');
    expect(element().textContent).toContain('Données consultées : Préparation d’un brouillon');
  });
});
