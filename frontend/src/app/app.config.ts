import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { MAT_FORM_FIELD_DEFAULT_OPTIONS } from '@angular/material/form-field';
import { provideRouter } from '@angular/router';

import { routes } from './app.routes';
import { authInterceptor } from './core/auth/auth.interceptor';
import { AuthService } from './core/auth/auth.service';

/**
 * Configuration globale de l'application Angular :
 * routage, client HTTP (avec l'intercepteur d'authentification) et réglages Angular Material.
 */
export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes),
    provideHttpClient(withInterceptors([authInterceptor])),
    // Avant le premier affichage, on restaure la session à partir du jeton stocké :
    // un rafraîchissement de la page ne déconnecte donc pas l'utilisateur.
    provideAppInitializer(() => inject(AuthService).restoreSession()),
    // Champs de formulaire « encadrés » partout, plus sobres que le style rempli par défaut.
    { provide: MAT_FORM_FIELD_DEFAULT_OPTIONS, useValue: { appearance: 'outline' } },
  ],
};
