import { inject, Injectable } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';

import { getErrorMessage } from '../models/api-error';

/**
 * Messages éphémères (« toasts ») en bas de l'écran (MatSnackBar) : confirmation d'une action ou erreur.
 * Centralise la configuration (durée, style) pour que les pages n'aient qu'une ligne à écrire.
 * À ne pas confondre avec les notifications métier (seuil atteint, rupture prévue, retard de livraison),
 * enregistrées par le backend et gérées dans features/notifications : ce service s'appelait
 * NotificationService avant l'étape 7 et a été renommé pour lever l'ambiguïté.
 */
@Injectable({ providedIn: 'root' })
export class ToastService {
  private readonly snackBar = inject(MatSnackBar);

  success(message: string): void {
    this.snackBar.open(message, 'OK', { duration: 3000 });
  }

  /** Accepte directement l'erreur HTTP : le message du backend est extrait par getErrorMessage. */
  error(error: unknown): void {
    // Une erreur reste affichée plus longtemps pour laisser le temps de la lire.
    this.snackBar.open(getErrorMessage(error), 'Fermer', { duration: 6000, panelClass: 'snackbar-error' });
  }
}
