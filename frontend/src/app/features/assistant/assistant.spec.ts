import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatTooltip } from '@angular/material/tooltip';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { AssistantChatResponse, AssistantStatus } from '../../shared/models/assistant';
import { PurchaseOrderSummary } from '../../shared/models/purchase-order';
import { Assistant } from './assistant';
import { PROVIDER_STORAGE_KEY } from './assistant.store';

const STATUS_URL = '/api/assistant/status';
const CHAT_URL = '/api/assistant/chat';

/** Statut du serveur : Gemini par défaut et configuré, Claude selon le test ; aucun si non configuré. */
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
    ...overrides,
  };
}

/**
 * Page « Assistant IA » : assistant non configuré, choix du fournisseur d'IA, brouillon préparé par l'IA,
 * envoi au clavier.
 */
describe('Assistant', () => {
  let fixture: ComponentFixture<Assistant>;
  let http: HttpTestingController;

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

  /** Bouton du sélecteur de fournisseur portant ce libellé (« Claude », « Gemini »). */
  function providerButton(label: string): HTMLButtonElement {
    const group = element().querySelector('mat-button-toggle-group');
    expect(group?.getAttribute('aria-label')).toBe("Modèle d'IA");
    const buttons = group!.querySelectorAll<HTMLButtonElement>('button');
    return Array.from(buttons).find((button) => button.textContent?.trim() === label)!;
  }

  function pressEnter(shiftKey: boolean): void {
    const field = element().querySelector('textarea') as HTMLTextAreaElement;
    field.value = 'Quels produits commander ?';
    field.dispatchEvent(new Event('input'));
    field.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', shiftKey }));
    render();
  }

  beforeEach(() => {
    localStorage.removeItem(PROVIDER_STORAGE_KEY);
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

  afterEach(() => {
    http.verify();
    localStorage.removeItem(PROVIDER_STORAGE_KEY);
  });

  it('explique comment activer l’assistant et masque la saisie s’il n’est pas configuré', () => {
    openPage(false);

    expect(element().textContent).toContain('fichier .env');
    expect(element().querySelector('textarea')).toBeNull();
    expect(element().querySelector('mat-button-toggle-group')).toBeNull();
  });

  describe('choix du fournisseur d’IA', () => {
    it('sélectionne le fournisseur par défaut et désactive celui sans clé, avec une infobulle', () => {
      openPage(true);

      expect(providerButton('Gemini').getAttribute('aria-checked')).toBe('true');
      expect(providerButton('Claude').getAttribute('aria-disabled')).toBe('true');
      expect(element().textContent).toContain('Modèle : gemini-3.5-flash-lite');
      const hints = fixture.debugElement
        .queryAll(By.directive(MatTooltip))
        .map((debug) => debug.injector.get(MatTooltip).message);
      expect(hints).toContain('Clé API absente (fichier .env)');
    });

    it('reprend le dernier choix mémorisé', () => {
      localStorage.setItem(PROVIDER_STORAGE_KEY, 'anthropic');
      openPage(true, true);

      expect(providerButton('Claude').getAttribute('aria-checked')).toBe('true');
      expect(element().textContent).toContain('Modèle : claude-opus-5-5');
    });

    it('ignore un choix mémorisé dont la clé a disparu', () => {
      localStorage.setItem(PROVIDER_STORAGE_KEY, 'anthropic');
      openPage(true, false);

      expect(providerButton('Gemini').getAttribute('aria-checked')).toBe('true');
    });

    it('envoie le fournisseur choisi et le désactive pendant la question', () => {
      openPage(true, true);
      providerButton('Claude').click();
      render();
      expect(localStorage.getItem(PROVIDER_STORAGE_KEY)).toBe('anthropic');

      pressEnter(false);
      expect(providerButton('Gemini').getAttribute('aria-disabled')).toBe('true');

      const request = http.expectOne(CHAT_URL);
      expect(request.request.body.provider).toBe('anthropic');
      request.flush(chatResponse({ provider: 'anthropic', model: 'claude-opus-5-5' }));
      render();
      expect(providerButton('Gemini').getAttribute('aria-disabled')).toBeNull();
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
  });

  it('envoie avec Entrée, pas avec Maj+Entrée', () => {
    openPage(true);

    pressEnter(true);
    http.expectNone(CHAT_URL);

    pressEnter(false);
    http.expectOne(CHAT_URL).flush(chatResponse());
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
