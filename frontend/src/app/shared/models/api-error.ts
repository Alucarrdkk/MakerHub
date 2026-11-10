/**
 * Format unique des erreurs renvoyées par le backend (GlobalExceptionHandler)
 * et fonction qui en tire un message lisible pour l'utilisateur.
 */
import { HttpErrorResponse } from '@angular/common/http';

export interface ApiError {
  status: number;
  message: string;
  /** Erreurs de validation par champ, ex. { fullName: "Le nom complet est obligatoire" } ; null s'il n'y en a pas. */
  fieldErrors: Record<string, string> | null;
}

/**
 * Les messages du backend sont déjà en français : on les affiche tels quels.
 * On ajoute le détail par champ s'il existe, et un message de secours si le serveur
 * n'a pas répondu (status 0) ou a renvoyé un corps inattendu.
 */
export function getErrorMessage(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) {
    return 'Une erreur inattendue est survenue.';
  }
  if (error.status === 0) {
    return 'Le serveur est injoignable. Vérifiez votre connexion.';
  }
  const apiError = error.error as Partial<ApiError> | null;
  if (!apiError?.message) {
    return 'Une erreur inattendue est survenue.';
  }
  const details = Object.values(apiError.fieldErrors ?? {});
  return [apiError.message, ...details].join(' ');
}
