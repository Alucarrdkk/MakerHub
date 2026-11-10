/**
 * Modèles liés aux bons de commande fournisseur, calqués exactement sur les DTO de /api/purchase-orders.
 * Les calculs (quantités proposées, montants, date de livraison prévue, retard) sont faits par le backend :
 * le front se contente de les afficher, avec quelques aides de saisie (conditionnement, produits ajoutables).
 */
import { Product } from './product';

/** Cycle de vie d'un bon (mêmes valeurs que l'énumération du backend). */
export type PurchaseOrderStatus = 'DRAFT' | 'VALIDATED' | 'PARTIALLY_RECEIVED' | 'RECEIVED' | 'CANCELLED';

/** Libellés français des statuts, utilisés partout où un statut est affiché. */
export const PURCHASE_ORDER_STATUS_LABELS: Record<PurchaseOrderStatus, string> = {
  DRAFT: 'Brouillon',
  VALIDATED: 'Validé',
  PARTIALLY_RECEIVED: 'Reçu partiellement',
  RECEIVED: 'Reçu',
  CANCELLED: 'Annulé',
};

/**
 * Variante de pastille (styles.scss) de chaque statut : neutre tant que rien n'est engagé (brouillon),
 * couleur principale pour un bon en cours, avertissement pour une réception incomplète, rouge pour l'annulation.
 */
export const PURCHASE_ORDER_STATUS_BADGES: Record<PurchaseOrderStatus, string> = {
  DRAFT: '',
  VALIDATED: 'badge--primary',
  PARTIALLY_RECEIVED: 'badge--warning',
  RECEIVED: 'badge--tertiary',
  CANCELLED: 'badge--error',
};

/** Une ligne de GET /api/purchase-orders : ce qu'il faut pour la liste, sans le détail des lignes. */
export interface PurchaseOrderSummary {
  id: number;
  /** Référence lisible du bon, ex. « BC-2026-0001 ». */
  reference: string;
  supplierId: number;
  supplierName: string;
  status: PurchaseOrderStatus;
  /** Date et heure au format ISO-8601. */
  createdAt: string;
  /** Date et heure de validation (ISO-8601) ; null tant que le bon est en brouillon. */
  validatedAt: string | null;
  /** Aujourd'hui + délai du fournisseur, fixée à la validation ("YYYY-MM-DD") ; null pour un brouillon. */
  expectedDeliveryDate: string | null;
  /** Calculé par le backend : la livraison prévue est dépassée. */
  late: boolean;
  lineCount: number;
  totalAmount: number;
}

export interface PurchaseOrderLine {
  id: number;
  productId: number;
  sku: string;
  name: string;
  unit: string;
  packSize: number;
  quantityOrdered: number;
  /** Quantité déjà livrée : renseignée par la réception (étape suivante), 0 avant. */
  quantityReceived: number;
  unitPrice: number;
  lineTotal: number;
  /** Explication en français de la quantité proposée ; null pour une ligne ajoutée à la main. */
  justification: string | null;
}

/** Réponse de GET /api/purchase-orders/{id} et de toutes les actions sur un bon. */
export interface PurchaseOrderDetail extends PurchaseOrderSummary {
  /** Nom de l'auteur ; null si le compte n'existe plus. */
  createdByName: string | null;
  supplierEmail: string | null;
  supplierLeadTimeDays: number;
  lines: PurchaseOrderLine[];
}

/** Réponse de POST /api/purchase-orders/proposals. */
export interface ProposalResult {
  orders: PurchaseOrderSummary[];
  createdLineCount: number;
}

/** Corps de POST /api/purchase-orders (brouillon vide). */
export interface CreatePurchaseOrderRequest {
  supplierId: number;
}

/** Corps de POST /api/purchase-orders/{id}/lines. */
export interface AddPurchaseOrderLineRequest {
  productId: number;
  quantity: number;
}

/** Corps de PUT /api/purchase-orders/{id}/lines/{lineId}. */
export interface UpdatePurchaseOrderLineRequest {
  quantity: number;
}

/** Mêmes bornes que la validation du backend pour la quantité d'une ligne. */
export const ORDER_QUANTITY_MIN = 1;
export const ORDER_QUANTITY_MAX = 1_000_000;

/**
 * Vrai si la quantité correspond à un nombre entier de colis. Une quantité hors conditionnement
 * n'est pas interdite (le fournisseur peut l'accepter) : elle déclenche seulement un avertissement.
 */
export function isPackMultiple(quantity: number, packSize: number): boolean {
  return packSize <= 1 || quantity % packSize === 0;
}

/**
 * Produits qu'on peut ajouter au bon : ceux de son fournisseur (le backend refuse les autres)
 * qui n'y figurent pas encore (on modifie alors la quantité de la ligne existante).
 */
export function productsAvailableForOrder(products: Product[], order: PurchaseOrderDetail): Product[] {
  const productIdsInOrder = new Set(order.lines.map((line) => line.productId));
  return products.filter(
    (product) => product.supplierId === order.supplierId && !productIdsInOrder.has(product.id),
  );
}

/**
 * Message affiché après la génération des propositions. On se fie au nombre de lignes créées :
 * c'est lui qui dit si quelque chose a réellement été proposé.
 */
export function proposalResultMessage(result: ProposalResult): string {
  if (result.createdLineCount === 0) {
    return 'Aucun produit à commander pour le moment.';
  }
  return `${result.orders.length} bon(s) en brouillon, ${result.createdLineCount} ligne(s) proposée(s).`;
}
