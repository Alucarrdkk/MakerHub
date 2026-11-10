/**
 * Modèles liés aux mouvements de stock, calqués exactement sur les DTO de l'API /api/stock-movements.
 * Un mouvement n'est jamais modifié ni supprimé : l'historique garantit la traçabilité du stock.
 */

/** Sens du mouvement (mêmes valeurs que l'énumération du backend). */
export type StockMovementType = 'IN' | 'OUT';

/** Libellés français des types, utilisés partout où un type est affiché. */
export const STOCK_MOVEMENT_TYPE_LABELS: Record<StockMovementType, string> = {
  IN: 'Entrée',
  OUT: 'Sortie',
};

export interface StockMovement {
  id: number;
  productId: number;
  /** Référence et nom du produit, fournis par l'API pour éviter un second appel à l'affichage. */
  productSku: string;
  productName: string;
  unit: string;
  type: StockMovementType;
  /** Toujours positive : c'est `type` qui indique s'il s'agit d'un ajout ou d'un retrait. */
  quantity: number;
  /** Stock du produit juste après ce mouvement. */
  stockAfter: number;
  reason: string | null;
  /** Date et heure au format ISO-8601. */
  createdAt: string;
  /** Nom de l'auteur ; null si le compte n'existe plus ou si le mouvement n'a pas d'auteur connu. */
  createdByName: string | null;
}

/** Corps de POST /api/stock-movements. */
export interface StockMovementRequest {
  productId: number;
  type: StockMovementType;
  quantity: number;
  reason: string | null;
}

/** Critères de GET /api/stock-movements : un filtre à null n'est pas envoyé au serveur. */
export interface StockMovementFilter {
  productId: number | null;
  type: StockMovementType | null;
  /** Numéro de page à partir de 0. */
  page: number;
  size: number;
}

/**
 * Stock obtenu après un mouvement : même calcul que le backend, utilisé pour l'aperçu
 * dans le dialogue de saisie. Le résultat peut être négatif : c'est à l'appelant de le refuser.
 */
export function stockAfterMovement(currentStock: number, type: StockMovementType, quantity: number): number {
  return type === 'IN' ? currentStock + quantity : currentStock - quantity;
}
