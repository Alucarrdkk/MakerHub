/**
 * Modèles liés aux produits, calqués exactement sur les DTO de l'API /api/products.
 */

/**
 * Taux de TVA belges applicables à un produit, en pourcentage entier : mêmes valeurs que la validation
 * du backend. Un type fermé plutôt que `number` : le compilateur refuse un taux que le serveur rejetterait.
 */
export type VatRate = 21 | 12 | 6 | 0;

/** Taux attribué par défaut à un nouveau produit : le taux normal, celui de la grande majorité des articles. */
export const DEFAULT_VAT_RATE: VatRate = 21;

/**
 * Taux proposés dans le formulaire produit, du plus courant au plus rare, avec leur libellé.
 * Un tableau (et non un Record) : l'ordre d'affichage du sélecteur est ainsi garanti.
 */
export const VAT_RATE_OPTIONS: readonly { value: VatRate; label: string }[] = [
  { value: 21, label: '21 % (taux normal)' },
  { value: 12, label: '12 % (taux intermédiaire)' },
  { value: 6, label: '6 % (taux réduit)' },
  { value: 0, label: '0 %' },
];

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
  /** Prix unitaire HTVA : tous les montants affichés dans l'application sont hors TVA. */
  unitPrice: number;
  /** Taux de TVA du produit, en pourcentage entier (21, 12, 6 ou 0). Seul le PDF des bons l'applique. */
  vatRate: VatRate;
  /**
   * Délai de livraison de ce produit, en jours : seule valeur utilisée par la prévision des ruptures,
   * les quantités proposées et la date de livraison prévue d'un bon.
   */
  leadTimeDays: number;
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
  /** Obligatoire : le serveur refuse (400) toute valeur hors de 0, 6, 12 et 21. */
  vatRate: VatRate;
  /** Obligatoire, entier de 0 à 365 (mêmes bornes que le serveur). */
  leadTimeDays: number;
  supplierId: number;
}

/** Mêmes bornes que la validation du backend pour le délai de livraison (produit comme fournisseur). */
export const LEAD_TIME_MIN = 0;
export const LEAD_TIME_MAX = 365;
