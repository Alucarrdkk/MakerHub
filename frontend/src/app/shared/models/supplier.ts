/**
 * Modèles liés aux fournisseurs, calqués exactement sur les DTO de l'API /api/suppliers.
 */

export interface Supplier {
  id: number;
  name: string;
  /** Coordonnées facultatives : null si non renseignées. */
  email: string | null;
  phone: string | null;
  /** Délai de livraison en jours, utilisé plus tard pour calculer les quantités à commander. */
  leadTimeDays: number;
}

/** Corps de POST /api/suppliers et de PUT /api/suppliers/{id} (mêmes champs dans les deux cas). */
export interface SupplierRequest {
  name: string;
  email: string | null;
  phone: string | null;
  leadTimeDays: number;
}
