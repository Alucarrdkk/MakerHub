/**
 * Plafond commun des quantités saisies (quantité d'un mouvement ou d'une ligne de bon,
 * seuil minimum et conditionnement d'un produit), identique au @Max(1_000_000) du backend.
 * Il bloque une faute de frappe (zéros en trop) avant qu'elle ne fausse le stock ou les calculs.
 */
export const QUANTITY_MAX = 1_000_000;
