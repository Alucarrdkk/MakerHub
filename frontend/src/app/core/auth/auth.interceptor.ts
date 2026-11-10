import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';

import { AuthService } from './auth.service';

const LOGIN_URL = '/api/auth/login';

/**
 * Intercepteur appliqué à toutes les requêtes HTTP de l'application.
 *
 * 1. Il ajoute l'en-tête « Authorization: Bearer <jeton> » : les services n'ont donc
 *    jamais à s'occuper du jeton eux-mêmes.
 * 2. Si le backend répond 401 (jeton expiré ou invalide), la session n'a plus de valeur :
 *    on déconnecte l'utilisateur et on le renvoie vers la page de connexion.
 *    C'est le SEUL endroit qui gère le 401, y compris pour /api/auth/me au démarrage.
 *    Les autres erreurs (403, 409, serveur injoignable…) ne déconnectent pas : elles sont
 *    simplement transmises à l'appelant.
 *
 * La requête de connexion est exclue des deux traitements : elle n'a pas besoin de jeton
 * (un ancien jeton expiré pourrait même la faire échouer), et un 401 y signifie simplement
 * « identifiants incorrects », message que la page de connexion affiche elle-même.
 */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  if (request.url === LOGIN_URL) {
    return next(request);
  }

  const authService = inject(AuthService);
  const token = authService.getToken();
  const authorizedRequest = token
    ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } })
    : request;

  return next(authorizedRequest).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401) {
        authService.logout();
      }
      // L'erreur est relancée pour que l'appelant puisse quand même réagir (toast, état de chargement…).
      return throwError(() => error);
    }),
  );
};
