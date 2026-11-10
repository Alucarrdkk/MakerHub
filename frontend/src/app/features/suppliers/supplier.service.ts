import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { Supplier, SupplierRequest } from '../../shared/models/supplier';

const API_URL = '/api/suppliers';

/**
 * Accès à l'API des fournisseurs (ouverte aux deux rôles).
 * Également utilisé par le formulaire produit pour remplir la liste des fournisseurs.
 */
@Injectable({ providedIn: 'root' })
export class SupplierService {
  private readonly http = inject(HttpClient);

  /** Liste déjà triée par nom par le backend. */
  getAll(): Observable<Supplier[]> {
    return this.http.get<Supplier[]>(API_URL);
  }

  create(request: SupplierRequest): Observable<Supplier> {
    return this.http.post<Supplier>(API_URL, request);
  }

  update(id: number, request: SupplierRequest): Observable<Supplier> {
    return this.http.put<Supplier>(`${API_URL}/${id}`, request);
  }

  delete(id: number): Observable<void> {
    return this.http.delete<void>(`${API_URL}/${id}`);
  }
}
