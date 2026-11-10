import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { Product, ProductRequest } from '../../shared/models/product';

const API_URL = '/api/products';

/** Accès à l'API des produits (ouverte aux deux rôles). */
@Injectable({ providedIn: 'root' })
export class ProductService {
  private readonly http = inject(HttpClient);

  /**
   * Liste triée par nom. Le filtrage par référence ou nom est fait par le serveur :
   * le paramètre `search` n'est envoyé que s'il contient du texte.
   */
  getAll(search = ''): Observable<Product[]> {
    const term = search.trim();
    const params = term ? new HttpParams().set('search', term) : undefined;
    return this.http.get<Product[]>(API_URL, { params });
  }

  create(request: ProductRequest): Observable<Product> {
    return this.http.post<Product>(API_URL, request);
  }

  update(id: number, request: ProductRequest): Observable<Product> {
    return this.http.put<Product>(`${API_URL}/${id}`, request);
  }

  delete(id: number): Observable<void> {
    return this.http.delete<void>(`${API_URL}/${id}`);
  }
}
