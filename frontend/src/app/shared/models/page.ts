/**
 * Page de résultats renvoyée par les listes paginées côté serveur (ex. GET /api/stock-movements).
 * Générique : la même forme servira aux autres historiques (bons de commande, notifications…).
 */
export interface Page<T> {
  content: T[];
  /** Numéro de la page renvoyée, à partir de 0 (comme mat-paginator). */
  page: number;
  size: number;
  /** Nombre total d'éléments, toutes pages confondues : sert à la longueur du paginateur. */
  totalElements: number;
  totalPages: number;
}
