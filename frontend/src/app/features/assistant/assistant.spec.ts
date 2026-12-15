import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { AssistantChatResponse, AssistantStatus } from '../../shared/models/assistant';
import { PurchaseOrderSummary } from '../../shared/models/purchase-order';
import { Assistant } from './assistant';

const STATUS_URL = '/api/assistant/status';
const CHAT_URL = '/api/assistant/chat';

/** Statut du serveur : Gemini en vigueur et configuré, Claude selon le test ; aucun si non configuré. */
function statusOf(configured: boolean, claudeConfigured = false): AssistantStatus {
  return {
    configured,
    provider: 'google-genai',
    model: 'gemini-3.5-flash-lite',
    providers: [
      { id: 'anthropic', label: 'Claude', model: 'claude-opus-5-5', configured: claudeConfigured },
      { id: 'google-genai', label: 'Gemini', model: 'gemini-3.5-flash-lite', configured },
    ],
  };
}

/** Réponse de l'assistant ; par défaut, donnée par Gemini. */
function chatResponse(overrides: Partial<AssistantChatResponse> = {}): AssistantChatResponse {
  return {
    reply: 'Ok',
    draftOrders: [],
    sources: [],
    truncated: false,
    provider: 'google-genai',
    model: 'gemini-3.5-flash-lite',
    inputTokens: null,
    outputTokens: null,
    estimatedCostUsd: null,
    ...overrides,
  };
}

/**
 * Page « Assistant IA » : assistant non configuré, rappel du fournisseur d'IA choisi par le responsable,
 * brouillon préparé par l'IA, envoi au clavier.
 */
describe('Assistant', () => {
  let fixture: ComponentFixture<Assistant>;
  let http: HttpTestingController;
  /** Rôle de l'utilisateur connecté : magasinier par défaut. */
  const isResponsable = signal(false);

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function render(): void {
    TestBed.tick();
  }

  function openPage(configured: boolean, claudeConfigured = false): void {
    http.expectOne(STATUS_URL).flush(statusOf(configured, claudeConfigured));
    render();
  }

  /** Mention du fournisseur sous la saisie, espaces regroupés comme le fait le navigateur. */
  function providerNote(): string | undefined {
    return element().querySelector('.provider-note')?.textContent?.replace(/\s+/g, ' ').trim();
  }

  function pressEnter(shiftKey: boolean): void {
    const field = element().querySelector('textarea') as HTMLTextAreaElement;
    field.value = 'Quels produits commander ?';
    field.dispatchEvent(new Event('input'));
    field.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', shiftKey }));
    render();
  }

  beforeEach(() => {
    isResponsable.set(false);
    TestBed.configureTestingModule({
      imports: [Assistant],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: AuthService, useValue: { currentUser: signal(null), isResponsable } },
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
    expect(element().querySelector('.provider-note')).toBeNull();
  });

  describe('fournisseur d’IA choisi par le responsable', () => {
    it('ne propose plus de choisir le fournisseur et n’envoie pas de fournisseur', () => {
      openPage(true, true);

      expect(element().querySelector('mat-button-toggle-group')).toBeNull();
      expect(element().querySelector('mat-radio-group')).toBeNull();
      pressEnter(false);
      const request = http.expectOne(CHAT_URL);
      expect(request.request.body).not.toHaveProperty('provider');
      request.flush(chatResponse());
    });

    it('rappelle au magasinier quel fournisseur rédige les réponses, sans lien pour le changer', () => {
      openPage(true);

      expect(providerNote()).toBe(
        'Réponses rédigées par Gemini (gemini-3.5-flash-lite), choisi par le responsable.',
      );
      expect(element().querySelector('.provider-note a')).toBeNull();
    });

    it('propose au responsable un lien « Modifier » vers les paramètres', () => {
      isResponsable.set(true);
      openPage(true);

      const link = element().querySelector('.provider-note a');
      expect(link?.textContent?.trim()).toBe('Modifier');
      expect(link?.getAttribute('href')).toBe('/settings');
    });

    it('indique sous la réponse qui a répondu', () => {
      openPage(true, true);
      pressEnter(false);
      http.expectOne(CHAT_URL).flush(chatResponse());
      render();

      expect(element().querySelector('.answered-by')?.textContent).toContain(
        'Gemini · gemini-3.5-flash-lite',
      );
    });

    it('indique sous la réponse les jetons consommés et le coût estimé', () => {
      openPage(true, true);
      pressEnter(false);
      http
        .expectOne(CHAT_URL)
        .flush(chatResponse({ inputTokens: 13331, outputTokens: 876, estimatedCostUsd: 0.006189 }));
      render();

      expect(element().querySelector('.answered-by')?.textContent?.replace(/\s+/g, ' ')).toContain(
        'Gemini · gemini-3.5-flash-lite · 13 331 + 876 jetons · ≈ 0,0062 $',
      );
    });
  });

  it('envoie avec Entrée, pas avec Maj+Entrée', () => {
    openPage(true);

    pressEnter(true);
    http.expectNone(CHAT_URL);

    pressEnter(false);
    http.expectOne(CHAT_URL).flush(chatResponse());
  });

  it('envoie avec le bouton « Envoyer », sans recharger la page', () => {
    openPage(true);
    const field = element().querySelector('textarea') as HTMLTextAreaElement;
    field.value = 'Quels produits commander ?';
    field.dispatchEvent(new Event('input'));
    render();

    const submit = new Event('submit', { cancelable: true });
    element().querySelector('form.composer')?.dispatchEvent(submit);
    render();

    // Envoi natif bloqué : sinon le navigateur rechargerait la page.
    expect(submit.defaultPrevented).toBe(true);
    http.expectOne(CHAT_URL).flush(chatResponse());
    render();
    // Le champ vidé après l'envoi n'est pas affiché en erreur.
    expect(element().querySelector('.mat-form-field-invalid')).toBeNull();
  });

  it('annonce l’attente puis la réponse dans la zone aria-live permanente', () => {
    openPage(true);
    const liveRegion = () => element().querySelector('[aria-live="polite"]')?.textContent?.trim();

    pressEnter(false);
    expect(liveRegion()).toBe("L'assistant consulte les données…");

    http.expectOne(CHAT_URL).flush(chatResponse({ reply: '**Rien** à commander.' }));
    render();
    expect(liveRegion()).toBe("Réponse de l'assistant : Rien à commander.");
  });

  it('affiche le lien vers le brouillon créé par l’IA et rappelle qu’il reste à valider', () => {
    openPage(true);
    pressEnter(false);
    const draft = { id: 412, reference: 'BC-2026-0412', status: 'DRAFT' } as PurchaseOrderSummary;
    http.expectOne(CHAT_URL).flush(
      chatResponse({
        reply: 'Le brouillon est prêt.',
        draftOrders: [draft],
        sources: ['Préparation d’un brouillon'],
      }),
    );
    render();

    const link = element().querySelector('a[href="/orders/412"]');
    expect(link?.textContent).toContain('Ouvrir le brouillon BC-2026-0412');
    expect(element().textContent).toContain('Brouillon à vérifier et valider');
    expect(element().textContent).toContain('Données consultées : Préparation d’un brouillon');
  });
});
