import { HttpErrorResponse } from '@angular/common/http';
import { TimeoutError } from 'rxjs';

import { aiErrorMessage, CLIENT_TIMEOUT_MESSAGE, modelLabel } from './assistant';

/** Pastille du modèle et messages d'erreur de l'IA. */
describe('Assistant IA : modèles', () => {
  it('nomme le fournisseur dans la pastille du modèle', () => {
    expect(modelLabel({ configured: true, provider: 'anthropic', model: 'claude-opus-5-5' })).toBe(
      'Claude · claude-opus-5-5',
    );
    expect(
      modelLabel({ configured: true, provider: 'google-genai', model: 'gemini-3.5-flash' }),
    ).toBe('Gemini · gemini-3.5-flash');
    expect(modelLabel({ configured: false, provider: 'openai', model: 'x' })).toBe('openai · x');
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
