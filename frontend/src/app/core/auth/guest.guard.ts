import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { AuthService } from './auth.service';

/**
 * Inverse de authGuard, posé sur /login : un utilisateur déjà connecté
 * n'a rien à faire sur la page de connexion, on l'envoie au tableau de bord.
 */
export const guestGuard: CanActivateFn = () => {
  const authService = inject(AuthService);
  return !authService.isLoggedIn() || inject(Router).createUrlTree(['/']);
};
