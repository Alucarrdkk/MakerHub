import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { AuthService } from './auth.service';

/**
 * Protège les pages réservées aux utilisateurs connectés.
 * La session a déjà été restaurée au démarrage (provideAppInitializer), donc le signal
 * currentUser est fiable ici. Renvoyer un UrlTree demande au routeur de rediriger.
 */
export const authGuard: CanActivateFn = () => {
  const authService = inject(AuthService);
  return authService.isLoggedIn() || inject(Router).createUrlTree(['/login']);
};
