import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { Page } from '../../shared/models/page';
import { StockMovement, StockMovementFilter, StockMovementRequest } from '../../shared/models/stock-movement';

const API_URL = '/api/stock-movements';

/**
 * Accès à l'API des mouvements de stock (ouverte aux deux rôles).
 * Pas de modification ni de suppression : un mouvement enregistré fait partie de l'historique.
 */
@Injectable({ providedIn: 'root' })
export class StockMovementService {
  private readonly http = inject(HttpClient);

  /**
   * Une page de l'historique, du plus récent au plus ancien (tri fait par le serveur).
   * Les filtres à null ne sont pas envoyés : le serveur renvoie alors tous les produits / tous les types.
   */
  getPage(filter: StockMovementFilter): Observable<Page<StockMovement>> {
    let params = new HttpParams().set('page', filter.page).set('size', filter.size);
    if (filter.productId !== null) {
      params = params.set('productId', filter.productId);
    }
    if (filter.type !== null) {
      params = params.set('type', filter.type);
    }
    return this.http.get<Page<StockMovement>>(API_URL, { params });
  }

  /** Enregistre le mouvement ; c'est le backend qui met à jour le stock du produit. */
  create(request: StockMovementRequest): Observable<StockMovement> {
    return this.http.post<StockMovement>(API_URL, request);
  }
}
