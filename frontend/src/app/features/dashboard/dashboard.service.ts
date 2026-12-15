import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { DashboardOverview } from '../../shared/models/dashboard';

/**
 * Accès à l'API du tableau de bord (deux rôles), en lecture seule : une seule requête renvoie
 * les compteurs et les trois listes, calculés par le backend à partir des mêmes services que les autres pages.
 */
@Injectable({ providedIn: 'root' })
export class DashboardService {
  private readonly http = inject(HttpClient);

  getOverview(): Observable<DashboardOverview> {
    return this.http.get<DashboardOverview>('/api/dashboard');
  }
}
