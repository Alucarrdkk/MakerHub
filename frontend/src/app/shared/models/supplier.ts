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
   * Délai de livraison en jours. Il sert à la prévision des ruptures (statuts CRITICAL / TO_ORDER),
   * au calcul de la quantité proposée et à la date de livraison prévue d'un bon validé.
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
