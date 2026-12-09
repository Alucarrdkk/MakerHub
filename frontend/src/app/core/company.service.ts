import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { Company, CompanyRequest } from '../shared/models/company';

const API_URL = '/api/company';

/**
 * Accès à l'API de la fiche entreprise. La lecture est ouverte aux deux rôles (le nom s'affiche sous le
 * logo pour tout le monde) ; la modification est réservée au responsable (403 sinon).
 */
@Injectable({ providedIn: 'root' })
export class CompanyService {
  private readonly http = inject(HttpClient);

  get(): Observable<Company> {
    return this.http.get<Company>(API_URL);
  }

  /** Renvoie la fiche enregistrée, avec l'auteur et la date de la modification. */
  update(request: CompanyRequest): Observable<Company> {
    return this.http.put<Company>(API_URL, request);
  }
}
