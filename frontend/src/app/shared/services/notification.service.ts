import { inject, Injectable } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';

import { getErrorMessage } from '../models/api-error';

/**
 * Notifications courtes en bas de l'écran (MatSnackBar).
 * Centralise la configuration (durée, style) pour que les pages n'aient qu'une ligne à écrire.
 */
@Injectable({ providedIn: 'root' })
export class NotificationService {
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
