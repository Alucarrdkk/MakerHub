import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, timeout } from 'rxjs';

import { AI_REQUEST_TIMEOUT_MS } from '../../shared/models/assistant';
import { Page } from '../../shared/models/page';
import { WeeklyReportDetail, WeeklyReportSummary } from '../../shared/models/weekly-report';

const API_URL = '/api/weekly-reports';

/** Accès à l'API des rapports hebdomadaires (ouverte aux deux rôles). */
@Injectable({ providedIn: 'root' })
export class WeeklyReportService {
  private readonly http = inject(HttpClient);

  /** Une page de rapports, la semaine la plus récente d'abord (tri fait par le serveur). */
  getPage(page: number, size: number): Observable<Page<WeeklyReportSummary>> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<Page<WeeklyReportSummary>>(API_URL, { params });
  }

  getById(id: number): Observable<WeeklyReportDetail> {
    return this.http.get<WeeklyReportDetail>(`${API_URL}/${id}`);
  }

  /**
   * Génère (ou remplace) le rapport de la dernière semaine complète. La rédaction par l'IA peut prendre
   * jusqu'à 90 s côté serveur : même délai d'abandon côté navigateur que pour l'assistant.
   */
  generate(): Observable<WeeklyReportDetail> {
    return this.http
      .post<WeeklyReportDetail>(`${API_URL}/generate`, null)
      .pipe(timeout(AI_REQUEST_TIMEOUT_MS));
  }
}
