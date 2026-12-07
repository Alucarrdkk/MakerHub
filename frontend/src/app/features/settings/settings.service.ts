import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { Settings, SettingsRequest } from '../../shared/models/settings';

const API_URL = '/api/settings';

/**
 * Accès à l'API des paramètres de gestion. La lecture est ouverte aux deux rôles (la page Prévisions
 * affiche les valeurs courantes) ; la modification est réservée au responsable (403 sinon).
 */
@Injectable({ providedIn: 'root' })
export class SettingsService {
  private readonly http = inject(HttpClient);

  get(): Observable<Settings> {
    return this.http.get<Settings>(API_URL);
  }

  /** Renvoie les paramètres enregistrés, avec l'auteur et la date de la modification. */
  update(request: SettingsRequest): Observable<Settings> {
    return this.http.put<Settings>(API_URL, request);
  }
}
