import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { AiUsageSummary } from '../../shared/models/ai-usage';

/** Coût de l'IA, réservé au responsable (403 sinon). */
@Injectable({ providedIn: 'root' })
export class AiUsageService {
  private readonly http = inject(HttpClient);

  getSummary(): Observable<AiUsageSummary> {
    return this.http.get<AiUsageSummary>('/api/ai-usage/summary');
  }
}
