import { HttpErrorResponse } from '@angular/common/http';
import { TimeoutError } from 'rxjs';

import {
  aiErrorMessage,
  answeredByLabel,
  AssistantProviderInfo,
  AssistantStatus,
  CLIENT_TIMEOUT_MESSAGE,
  currentProviderName,
  usageLabel,
} from './assistant';

/** Mention « qui a répondu » et messages d'erreur de l'IA. */
describe('Assistant IA : modèles', () => {
  it('nomme le fournisseur qui a répondu à partir de la liste du statut', () => {
    const providers: AssistantProviderInfo[] = [
      { id: 'anthropic', label: 'Claude', model: 'claude-opus-5-5', configured: true },
    ];
    expect(answeredByLabel(providers, { provider: 'anthropic', model: 'claude-opus-5-5' })).toBe(
      'Claude · claude-opus-5-5',
    );
    // Absent de la liste : l'identifiant est affiché tel quel.
    expect(answeredByLabel(providers, { provider: 'google-genai', model: 'gemini-x' })).toBe(
      'google-genai · gemini-x',
    );
  });

  it('résume les jetons et le coût estimé d’une réponse', () => {
    // Intl sépare les milliers par une espace insécable fine : normalisée pour la comparaison.
    const label = (value: string) => value.replace(/\s/g, ' ');
    expect(
      label(usageLabel({ inputTokens: 13331, outputTokens: 876, estimatedCostUsd: 0.001771 })),
    ).toBe('13 331 + 876 jetons · ≈ 0,0018 $');
    expect(
      label(usageLabel({ inputTokens: 13331, outputTokens: 876, estimatedCostUsd: 0.070844 })),
    ).toBe('13 331 + 876 jetons · ≈ 0,071 $');
    // Modèle sans prix configuré : les jetons, sans chiffre inventé.
    expect(
      label(usageLabel({ inputTokens: 1000, outputTokens: 100, estimatedCostUsd: null })),
    ).toBe('1 000 + 100 jetons · coût inconnu');
    // Jetons inconnus : rien à afficher.
    expect(usageLabel({ inputTokens: null, outputTokens: null, estimatedCostUsd: null })).toBe('');
  });

  it('nomme le fournisseur en vigueur avec son modèle, ou par son identifiant s’il est inconnu', () => {
    const status: AssistantStatus = {
      configured: true,
      provider: 'google-genai',
      model: 'gemini-3.5-flash-lite',
      providers: [
        { id: 'google-genai', label: 'Gemini', model: 'gemini-3.5-flash-lite', configured: true },
      ],
    };
    expect(currentProviderName(status)).toBe('Gemini (gemini-3.5-flash-lite)');
    expect(currentProviderName({ ...status, providers: [] })).toBe(
      'google-genai (gemini-3.5-flash-lite)',
    );
  });

  it('affiche tel quel le message français renvoyé par le serveur', () => {
    const notConfigured = new HttpErrorResponse({
      status: 503,
      error: { status: 503, message: "L'assistant IA n'est pas configuré : …", fieldErrors: null },
    });
    expect(aiErrorMessage(notConfigured)).toBe("L'assistant IA n'est pas configuré : …");
  });

  it('prend un message de secours si la réponse d’erreur n’a pas de corps JSON (proxy)', () => {
    const gatewayTimeout = new HttpErrorResponse({
      status: 504,
      error: '<html>Gateway Timeout</html>',
    });
    expect(aiErrorMessage(gatewayTimeout)).toBe(CLIENT_TIMEOUT_MESSAGE);
    expect(aiErrorMessage(new HttpErrorResponse({ status: 502, error: null }))).toContain(
      "Le service d'IA a renvoyé une erreur",
    );
  });

  it('explique l’abandon côté navigateur et le serveur injoignable', () => {
    expect(aiErrorMessage(new TimeoutError())).toBe(CLIENT_TIMEOUT_MESSAGE);
    expect(aiErrorMessage(new HttpErrorResponse({ status: 0 }))).toContain('injoignable');
  });
});
