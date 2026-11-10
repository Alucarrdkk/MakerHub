import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { CreateUserRequest, UpdateUserRequest, User } from '../../shared/models/user';

const API_URL = '/api/users';

/** Accès à l'API de gestion des comptes (réservée au rôle RESPONSABLE). */
@Injectable({ providedIn: 'root' })
export class UserService {
  private readonly http = inject(HttpClient);

  getAll(): Observable<User[]> {
    return this.http.get<User[]>(API_URL);
  }

  create(request: CreateUserRequest): Observable<User> {
    return this.http.post<User>(API_URL, request);
  }

  update(id: number, request: UpdateUserRequest): Observable<User> {
    return this.http.put<User>(`${API_URL}/${id}`, request);
  }

  delete(id: number): Observable<void> {
    return this.http.delete<void>(`${API_URL}/${id}`);
  }
}
