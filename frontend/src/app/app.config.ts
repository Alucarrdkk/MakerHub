import { registerLocaleData } from '@angular/common';
import localeFr from '@angular/common/locales/fr';
import {
  ApplicationConfig,
  DEFAULT_CURRENCY_CODE,
  inject,
  LOCALE_ID,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { MAT_FORM_FIELD_DEFAULT_OPTIONS } from '@angular/material/form-field';
import { MatPaginatorIntl } from '@angular/material/paginator';
import { provideRouter, TitleStrategy } from '@angular/router';

import { routes } from './app.routes';
import { authInterceptor } from './core/auth/auth.interceptor';
import { AuthService } from './core/auth/auth.service';
import { PageTitleStrategy } from './core/page-title.strategy';
import { FrenchPaginatorIntl } from './shared/i18n/french-paginator-intl';

// Données de format françaises (séparateurs, symbole €…) utilisées par les pipes number et currency :
// « 1 250,50 € » au lieu de « €1,250.50 ».
registerLocaleData(localeFr);

/**
 * Configuration globale de l'application Angular :
 * routage, client HTTP (avec l'intercepteur d'authentification), format français
 * et réglages Angular Material.
 */
export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes),
    // Titre de l'onglet « Page — Prévistock », d'après la propriété `title` de chaque route.
    { provide: TitleStrategy, useClass: PageTitleStrategy },
    provideHttpClient(withInterceptors([authInterceptor])),
    // Avant le premier affichage, on restaure la session à partir du jeton stocké :
    // un rafraîchissement de la page ne déconnecte donc pas l'utilisateur.
    provideAppInitializer(() => inject(AuthService).restoreSession()),
    { provide: LOCALE_ID, useValue: 'fr' },
    // Tous les montants de l'application sont en euros.
    { provide: DEFAULT_CURRENCY_CODE, useValue: 'EUR' },
    // Champs de formulaire « encadrés » partout, plus sobres que le style rempli par défaut.
    { provide: MAT_FORM_FIELD_DEFAULT_OPTIONS, useValue: { appearance: 'outline' } },
    // Paginateurs en français (« Éléments par page », « 1 – 20 sur 135 »).
    { provide: MatPaginatorIntl, useClass: FrenchPaginatorIntl },
  ],
};
