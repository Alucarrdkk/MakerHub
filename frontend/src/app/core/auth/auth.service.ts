import { HttpClient } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, map, Observable, of, tap } from 'rxjs';

import { LoginRequest, LoginResponse } from '../../shared/models/auth';
import { User } from '../../shared/models/user';

/** Clé du jeton dans le localStorage : il survit ainsi à un rafraîchissement de la page. */
const TOKEN_KEY = 'makerhub.token';

/**
 * Service d'authentification : connexion, déconnexion, jeton JWT
 * et utilisateur connecté (exposé sous forme de signal pour tous les composants).
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  /** Signal modifiable gardé privé : seul ce service peut changer l'utilisateur connecté. */
  private readonly user = signal<User | null>(null);

  readonly currentUser = this.user.asReadonly();
  readonly isLoggedIn = computed(() => this.user() !== null);
  /** Sert à masquer ce qui est réservé au responsable ; le serveur vérifie de toute façon les droits. */
  readonly isResponsable = computed(() => this.user()?.role === 'RESPONSABLE');

  login(credentials: LoginRequest): Observable<User> {
    return this.http.post<LoginResponse>('/api/auth/login', credentials).pipe(
      tap((response) => {
        localStorage.setItem(TOKEN_KEY, response.token);
        this.user.set(response.user);
      }),
      map((response) => response.user),
    );
  }

  logout(): void {
    localStorage.removeItem(TOKEN_KEY);
    this.user.set(null);
    this.router.navigate(['/login']);
  }

  getToken(): string | null {
    return localStorage.getItem(TOKEN_KEY);
  }

  /**
   * Relit l'utilisateur connecté auprès du backend.
   * Utile au démarrage, et après que l'utilisateur a modifié son propre compte
   * (son nom affiché dans la barre du haut doit suivre).
   */
  reloadCurrentUser(): Observable<User> {
    return this.http.get<User>('/api/auth/me').pipe(tap((user) => this.user.set(user)));
  }

  /**
   * Appelé une seule fois au démarrage de l'application (voir app.config.ts).
   * Le localStorage ne contient que le jeton : on redemande donc l'utilisateur au backend.
   *
   * - Jeton valide : l'utilisateur est rechargé, la session continue.
   * - Jeton expiré ou invalide (401) : c'est l'intercepteur, seul responsable des 401,
   *   qui efface le jeton et renvoie vers /login. Rien à faire ici.
   * - Serveur injoignable (backend en redémarrage…) : on garde le jeton, il servira au
   *   prochain chargement de la page ; en attendant, authGuard affiche la page de connexion.
   *
   * L'erreur est absorbée dans tous les cas pour ne jamais bloquer le démarrage.
   */
  restoreSession(): Observable<unknown> {
    if (!this.getToken()) {
      return of(null);
    }
    return this.reloadCurrentUser().pipe(catchError(() => of(null)));
  }
}
