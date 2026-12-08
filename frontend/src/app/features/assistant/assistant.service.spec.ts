import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { TimeoutError } from 'rxjs';

import { AI_REQUEST_TIMEOUT_MS } from '../../shared/models/assistant';
import { AssistantService } from './assistant.service';

/** Adresses et verbes de l'API de l'assistant, et abandon côté navigateur au bout du délai. */
describe('AssistantService', () => {
  let service: AssistantService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AssistantService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  it('lit le statut de l’assistant', () => {
    service.getStatus().subscribe();
    const request = http.expectOne('/api/assistant/status');
    expect(request.request.method).toBe('GET');
    request.flush({
      configured: false,
      provider: 'anthropic',
      model: 'claude-opus-5-5',
      providers: [],
    });
  });

  it('envoie la question et l’historique en POST', () => {
    const body = {
      message: 'Et chez Visserie ?',
      history: [{ role: 'USER' as const, content: 'Bonjour' }],
    };
    service.chat(body).subscribe();
    const request = http.expectOne('/api/assistant/chat');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(body);
    request.flush({
      reply: 'Ok',
      draftOrders: [],
      sources: [],
      truncated: false,
      provider: 'google-genai',
      model: 'gemini-3.5-flash-lite',
      inputTokens: 1200,
      outputTokens: 80,
      estimatedCostUsd: 0.0006,
    });
  });

  it('abandonne la requête au bout du délai côté navigateur', () => {
    vi.useFakeTimers();
    let failure: unknown;
    service
      .chat({ message: 'Question lente', history: [] })
      .subscribe({ error: (error) => (failure = error) });
    const request = http.expectOne('/api/assistant/chat');

    vi.advanceTimersByTime(AI_REQUEST_TIMEOUT_MS);

    expect(failure).toBeInstanceOf(TimeoutError);
    expect(request.cancelled).toBe(true);
  });
});
