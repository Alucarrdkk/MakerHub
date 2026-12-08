import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { AuthService } from '../../core/auth/auth.service';
import { AssistantChatRequest, AssistantChatResponse } from '../../shared/models/assistant';
import { User } from '../../shared/models/user';
import { AssistantStore, buildHistory, ChatExchange, truncateForHistory } from './assistant.store';

const CHAT_URL = '/api/assistant/chat';

function reply(text: string): AssistantChatResponse {
  return {
    reply: text,
    draftOrders: [],
    sources: [],
    truncated: false,
    provider: 'anthropic',
    model: 'claude-opus-5-5',
    inputTokens: null,
    outputTokens: null,
    estimatedCostUsd: null,
  };
}

/** Échange réussi, pour construire un historique sans passer par le serveur. */
function answered(id: number, question: string, answer: string): ChatExchange {
  return { id, question, state: 'answered', response: reply(answer) };
}

/** Historique côté client : limites du contrat (§5), erreurs, une question à la fois, changement d'utilisateur. */
describe('AssistantStore', () => {
  let store: AssistantStore;
  let http: HttpTestingController;
  const marc: User = { id: 1, username: 'marc', fullName: 'Marc Magasinier', role: 'MAGASINIER' };
  const currentUser = signal<User | null>(marc);

  /** Répond à la question en cours et renvoie le corps envoyé au serveur. */
  function answer(text: string): AssistantChatRequest {
    const request = http.expectOne(CHAT_URL);
    request.flush(reply(text));
    return request.request.body as AssistantChatRequest;
  }

  beforeEach(() => {
    currentUser.set(marc);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { currentUser } },
      ],
    });
    store = TestBed.inject(AssistantStore);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  describe('historique envoyé', () => {
    it('garde les 10 derniers messages, en commençant par USER et en alternant', () => {
      const exchanges = Array.from({ length: 7 }, (_, i) => answered(i, `Q${i}`, `R${i}`));

      const history = buildHistory(exchanges);

      expect(history).toHaveLength(10);
      expect(history[0]).toEqual({ role: 'USER', content: 'Q2' });
      expect(history.map((message) => message.role)).toEqual(
        Array.from({ length: 5 }, () => ['USER', 'ASSISTANT']).flat(),
      );
      expect(history.at(-1)).toEqual({ role: 'ASSISTANT', content: 'R6' });
    });

    it('exclut les échanges en erreur, en attente, ou à la réponse vide', () => {
      const exchanges: ChatExchange[] = [
        answered(1, 'Q1', 'R1'),
        { id: 2, question: 'Q2', state: 'failed', error: 'Erreur' },
        answered(3, 'Q3', '   '),
        { id: 4, question: 'Q4', state: 'pending' },
      ];

      expect(buildHistory(exchanges)).toEqual([
        { role: 'USER', content: 'Q1' },
        { role: 'ASSISTANT', content: 'R1' },
      ]);
    });

    it('tronque une réponse de plus de 4 000 caractères à 3 999 suivis de « … »', () => {
      const truncated = truncateForHistory('a'.repeat(5000));
      expect(truncated).toHaveLength(4000);
      expect(truncated.endsWith('a…')).toBe(true);
      expect(truncateForHistory('a'.repeat(4000))).toBe('a'.repeat(4000));
    });
  });

  it('envoie l’historique des échanges réussis avec la nouvelle question, sans fournisseur', () => {
    store.ask('Comment va le stock ?');
    expect(answer('Bien.')).toEqual({ message: 'Comment va le stock ?', history: [] });

    store.ask('  Et les retards ?  ');
    expect(answer('Aucun.')).toEqual({
      message: 'Et les retards ?',
      history: [
        { role: 'USER', content: 'Comment va le stock ?' },
        { role: 'ASSISTANT', content: 'Bien.' },
      ],
    });
    expect(store.exchanges().map((exchange) => exchange.state)).toEqual(['answered', 'answered']);
  });

  it('refuse une question vide, trop longue, ou posée pendant une autre', () => {
    expect(store.ask('   ')).toBe(false);
    expect(store.ask('a'.repeat(2001))).toBe(false);

    expect(store.ask('Première')).toBe(true);
    expect(store.pending()).toBe(true);
    expect(store.ask('Seconde')).toBe(false);

    answer('Ok');
    expect(store.pending()).toBe(false);
  });

  it('affiche le message du serveur en cas d’erreur et n’ajoute pas l’échange à l’historique', () => {
    store.ask('Prépare un bon');
    http
      .expectOne(CHAT_URL)
      .flush(
        { status: 503, message: "L'assistant IA n'est pas configuré.", fieldErrors: null },
        { status: 503, statusText: 'Service Unavailable' },
      );

    const failed = store.exchanges()[0];
    expect(failed).toMatchObject({ state: 'failed', error: "L'assistant IA n'est pas configuré." });

    store.ask('Autre question');
    expect(answer('Ok').history).toEqual([]);
  });

  it('repose une question en erreur à la fin de la conversation', () => {
    store.ask('Retards ?');
    http.expectOne(CHAT_URL).flush(null, { status: 502, statusText: 'Bad Gateway' });

    store.retry(store.exchanges()[0]);
    answer('Aucun retard.');

    expect(store.exchanges()).toHaveLength(1);
    expect(store.exchanges()[0]).toMatchObject({ question: 'Retards ?', state: 'answered' });
  });

  it('« Nouvelle conversation » efface tout et abandonne la question en cours', () => {
    store.ask('Question longue');
    const request = http.expectOne(CHAT_URL);

    store.reset();

    expect(request.cancelled).toBe(true);
    expect(store.exchanges()).toEqual([]);
    expect(store.pending()).toBe(false);
  });

  it('efface la conversation quand un autre utilisateur ouvre la page', () => {
    store.ensureOwner();
    store.ask('Question de Marc');
    answer('Réponse');

    store.ensureOwner();
    expect(store.exchanges()).toHaveLength(1);

    currentUser.set({ id: 2, username: 'rita', fullName: 'Rita Responsable', role: 'RESPONSABLE' });
    store.ensureOwner();
    expect(store.exchanges()).toEqual([]);
  });
});
