import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { Forecast } from '../../shared/models/forecast';

const API_URL = '/api/forecasts';

/**
 * Accès à l'API des prévisions de rupture (ouverte aux deux rôles), en lecture seule :
 * les prévisions sont recalculées par le backend à chaque appel à partir des mouvements de stock.
 */
@Injectable({ providedIn: 'root' })
export class ForecastService {
  private readonly http = inject(HttpClient);

  /** Tous les produits, déjà triés du plus urgent au moins urgent par le serveur. */
  getAll(): Observable<Forecast[]> {
    return this.http.get<Forecast[]>(API_URL);
  }
}
