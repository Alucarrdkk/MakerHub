import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, timeout } from 'rxjs';

import {
  AI_REQUEST_TIMEOUT_MS,
  AssistantChatRequest,
  AssistantChatResponse,
  AssistantStatus,
} from '../../shared/models/assistant';

const API_URL = '/api/assistant';

/**
 * Accès à l'API de l'assistant IA (ouverte aux deux rôles). Le serveur ne garde aucune conversation :
 * l'historique est construit et borné par AssistantStore, qui est le seul à appeler chat().
 */
@Injectable({ providedIn: 'root' })
export class AssistantService {
  private readonly http = inject(HttpClient);

  /** L'assistant est-il utilisable (clé API renseignée) ? Fournisseur et modèle, pour l'affichage. */
  getStatus(): Observable<AssistantStatus> {
    return this.http.get<AssistantStatus>(`${API_URL}/status`);
  }

  /**
   * Envoie une question. Le navigateur abandonne au bout de AI_REQUEST_TIMEOUT_MS (TimeoutError) :
   * l'abonnement est alors coupé, ce qui annule la requête HTTP.
   */
  chat(request: AssistantChatRequest): Observable<AssistantChatResponse> {
    return this.http
      .post<AssistantChatResponse>(`${API_URL}/chat`, request)
      .pipe(timeout(AI_REQUEST_TIMEOUT_MS));
  }
}
