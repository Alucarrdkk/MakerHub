import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { Role } from '../../shared/models/user';
import { AuthService } from './auth.service';

/**
 * Protège une page réservée à certains rôles.
 * Les rôles autorisés sont déclarés dans la définition de la route,
 * ex. { path: 'users', data: { roles: ['RESPONSABLE'] }, canActivate: [roleGuard] } :
 * un seul guard suffit ainsi pour toutes les pages, quel que soit le rôle exigé.
 * Un utilisateur sans le bon rôle est renvoyé vers le tableau de bord.
 * Ce contrôle n'est qu'un confort d'affichage : la vraie sécurité est assurée par le backend.
 */
export const roleGuard: CanActivateFn = (route) => {
  const allowedRoles = (route.data['roles'] ?? []) as Role[];
  const user = inject(AuthService).currentUser();
  const hasRole = user !== null && allowedRoles.includes(user.role);
  return hasRole || inject(Router).createUrlTree(['/']);
};
