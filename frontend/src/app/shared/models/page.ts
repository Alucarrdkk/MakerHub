/**
 * Page de résultats renvoyée par les listes paginées côté serveur (ex. GET /api/stock-movements).
 * Générique : la même forme servira aux autres historiques (ex. les notifications).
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

/**
 * Page vide, affichée quand le chargement a échoué : le tableau se vide, le paginateur revient à zéro
 * et le message d'erreur prend la place des lignes. Partagée par tous les écrans paginés.
 */
export function emptyPage<T>(size: number): Page<T> {
  return { content: [], page: 0, size, totalElements: 0, totalPages: 0 };
}
