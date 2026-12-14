/**
 * Modèles liés aux fournisseurs, calqués exactement sur les DTO de l'API /api/suppliers.
 */

export interface Supplier {
  id: number;
  name: string;
  /** Coordonnées facultatives : null si non renseignées. */
  email: string | null;
  phone: string | null;
  /**
   * Délai habituel de livraison, en jours. Il ne sert qu'à pré-remplir le délai d'un nouveau produit de ce
   * fournisseur : les calculs utilisent le délai propre à chaque produit (Product.leadTimeDays).
   * Le modifier ne change donc pas les produits existants.
   */
  leadTimeDays: number;
}

/** Corps de POST /api/suppliers et de PUT /api/suppliers/{id} (mêmes champs dans les deux cas). */
export interface SupplierRequest {
  name: string;
  email: string | null;
  phone: string | null;
  leadTimeDays: number;
}
