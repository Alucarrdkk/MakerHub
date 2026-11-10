/**
 * Modèles liés aux produits, calqués exactement sur les DTO de l'API /api/products.
 */

export interface Product {
  id: number;
  /** Référence interne du produit (affichée « Référence »). */
  sku: string;
  name: string;
  /** Unité de comptage du stock, ex. « pièce », « m », « kg ». */
  unit: string;
  currentStock: number;
  minThreshold: number;
  /** Conditionnement : quantité par colis, les commandes sont arrondies à ce multiple. */
  packSize: number;
  unitPrice: number;
  supplierId: number;
  /** Nom du fournisseur, fourni par l'API pour éviter un second appel à l'affichage. */
  supplierName: string;
  /** Calculé par le backend : stock actuel au seuil minimum ou en dessous (currentStock <= minThreshold). */
  belowThreshold: boolean;
}

/**
 * Corps de POST /api/products et de PUT /api/products/{id}.
 * currentStock n'y figure volontairement pas : le stock ne change que par les mouvements de stock.
 */
export interface ProductRequest {
  sku: string;
  name: string;
  unit: string;
  minThreshold: number;
  packSize: number;
  unitPrice: number;
  supplierId: number;
}
