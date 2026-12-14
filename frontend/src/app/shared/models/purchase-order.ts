/**
 * Modèles liés aux bons de commande fournisseur, calqués exactement sur les DTO de /api/purchase-orders.
 * Les calculs (quantités proposées, montants, date de livraison prévue, retard) sont faits par le backend :
 * le front se contente de les afficher, avec quelques aides de saisie (conditionnement, produits ajoutables,
 * quantités restant à recevoir).
 */
import { Product, VatRate } from './product';
import { QUANTITY_MAX } from './quantity-limits';
import { Role } from './user';

/**
 * Cycle de vie d'un bon (mêmes valeurs que l'énumération du backend).
 * PENDING_APPROVAL : bon au-delà du seuil d'approbation, soumis par le magasinier, en attente de la
 * décision d'un responsable (approuvé → VALIDATED, refusé ou retiré → DRAFT).
 */
export type PurchaseOrderStatus =
  | 'DRAFT'
  | 'PENDING_APPROVAL'
  | 'VALIDATED'
  | 'PARTIALLY_RECEIVED'
  | 'RECEIVED'
  | 'CLOSED'
  | 'CANCELLED';

/** Libellés français des statuts, utilisés partout où un statut est affiché. */
export const PURCHASE_ORDER_STATUS_LABELS: Record<PurchaseOrderStatus, string> = {
  DRAFT: 'Brouillon',
  PENDING_APPROVAL: 'À approuver',
  VALIDATED: 'Validé',
  PARTIALLY_RECEIVED: 'Reçu partiellement',
  RECEIVED: 'Reçu',
  CLOSED: 'Soldé',
  CANCELLED: 'Annulé',
};

/**
 * Variante de pastille (styles.scss) de chaque statut : neutre tant que rien n'est engagé (brouillon),
 * avertissement pour un bon qui attend une décision ou une réception incomplète, couleur principale pour
 * un bon en cours, vert pour un bon entièrement reçu, rouge pour l'annulation.
 * Un bon soldé est neutre lui aussi : il est terminé, il n'appelle plus aucune action.
 */
export const PURCHASE_ORDER_STATUS_BADGES: Record<PurchaseOrderStatus, string> = {
  DRAFT: '',
  PENDING_APPROVAL: 'badge--warning',
  VALIDATED: 'badge--primary',
  PARTIALLY_RECEIVED: 'badge--warning',
  RECEIVED: 'badge--success',
  CLOSED: '',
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
  /** Date et heure de validation (ISO-8601) ; null tant que le bon est en brouillon ou à approuver. */
  validatedAt: string | null;
  /** Aujourd'hui + délai du bon (ligne la plus longue), fixée à la validation ("YYYY-MM-DD") ; null avant la validation. */
  expectedDeliveryDate: string | null;
  /** Calculé par le backend : la livraison prévue est dépassée. */
  late: boolean;
  lineCount: number;
  totalAmount: number;
  /** Dernière soumission à approbation (ISO-8601) ; null si le bon n'a jamais été soumis. */
  submittedAt: string | null;
}

/**
 * Statut lu dans l'URL de la liste (?status=…), par exemple depuis un compteur du tableau de bord.
 * Une valeur inconnue est ignorée (null : tous les statuts) plutôt que d'envoyer au serveur un filtre qu'il refuserait.
 */
export function parseStatusParam(value: string | null): PurchaseOrderStatus | null {
  // Object.hasOwn et non « in » : « in » accepterait aussi « toString » ou « constructor », hérités de Object.
  return value !== null && Object.hasOwn(PURCHASE_ORDER_STATUS_LABELS, value)
    ? (value as PurchaseOrderStatus)
    : null;
}

/** Critères de GET /api/purchase-orders (liste paginée par le serveur). */
export interface PurchaseOrderFilter {
  /** null : tous les statuts. */
  status: PurchaseOrderStatus | null;
  /** Texte cherché dans la référence du bon ou le nom du fournisseur ; vide : pas de recherche. */
  search: string;
  /** Numéro de page à partir de 0. */
  page: number;
  /** Nombre de bons par page (1 à 100 côté serveur ; le paginateur propose 10, 20 ou 50). */
  size: number;
}

export interface PurchaseOrderLine {
  id: number;
  productId: number;
  sku: string;
  name: string;
  unit: string;
  packSize: number;
  quantityOrdered: number;
  /** Quantité déjà livrée, cumulée sur toutes les réceptions ; 0 avant la première. */
  quantityReceived: number;
  /** Calculé par le backend : ce qu'il reste à livrer (commandé − reçu, jamais négatif). */
  remainingQuantity: number;
  /** Prix unitaire HTVA, figé à la création de la ligne. */
  unitPrice: number;
  /**
   * Taux de TVA figé à la création de la ligne : changer ensuite le taux du produit ne modifie pas un bon
   * déjà préparé. Affiché pour information ; la TVA n'est calculée que sur le PDF (par le backend).
   */
  vatRate: VatRate;
  /** Total HTVA de la ligne. */
  lineTotal: number;
  /** Explication en français de la quantité proposée ; null pour une ligne ajoutée à la main. */
  justification: string | null;
}

/** Réponse de GET /api/purchase-orders/{id} et de toutes les actions sur un bon. */
export interface PurchaseOrderDetail extends PurchaseOrderSummary {
  /** Nom de l'auteur ; null si le compte n'existe plus. */
  createdByName: string | null;
  supplierEmail: string | null;
  /**
   * Délai de livraison du bon, en jours : le plus long des délais de ses produits (une livraison groupée
   * attend l'article le plus lent). La livraison prévue = date de validation + ce délai. Après validation,
   * c'est le délai appliqué (déduit des dates figées), même si les délais des produits ont changé depuis.
   */
  leadTimeDays: number;
  /** Auteur de la dernière soumission ; null si jamais soumis ou compte supprimé. */
  submittedByName: string | null;
  /** Qui a validé ou approuvé ; null avant validation et pour les bons validés avant l'étape 8b. */
  validatedByName: string | null;
  /** Dernier refus (ISO-8601), son auteur et son motif ; null si le bon n'a jamais été refusé. */
  rejectedAt: string | null;
  rejectedByName: string | null;
  rejectionReason: string | null;
  /** Calculé par le serveur : le total dépasse le seuil, un magasinier doit donc soumettre le bon. */
  approvalRequired: boolean;
  /** Seuil configuré côté serveur, renvoyé pour l'affichage : il n'est jamais écrit dans le front. */
  approvalThreshold: number;
  lines: PurchaseOrderLine[];
}

/**
 * Vrai si le dernier refus est la décision la plus récente sur le bon : refusé après sa dernière soumission
 * (ou jamais soumis depuis). Après « refus → nouvelle soumission → retrait », le refus porte sur une version
 * déjà corrigée : le bandeau « Refusé par … » ne doit donc plus s'afficher sur le brouillon.
 * Les dates ISO-8601 sont comparées en millisecondes (le serveur peut omettre des décimales).
 */
export function isRejectionLatestDecision(order: PurchaseOrderDetail): boolean {
  if (order.rejectedAt === null) {
    return false;
  }
  return order.submittedAt === null || Date.parse(order.rejectedAt) >= Date.parse(order.submittedAt);
}

/**
 * Bon « en préparation » (brouillon ou à approuver) de ce fournisseur, s'il y en a un : le serveur refuse
 * d'en créer un second (409), pour qu'une commande ne soit pas découpée en plusieurs bons sous le seuil.
 * Le dialogue « Nouveau bon » s'en sert pour proposer d'ouvrir le bon existant.
 */
export function orderInPreparationFor(
  orders: PurchaseOrderSummary[],
  supplierId: number,
): PurchaseOrderSummary | null {
  return (
    orders.find(
      (order) =>
        order.supplierId === supplierId &&
        (order.status === 'DRAFT' || order.status === 'PENDING_APPROVAL'),
    ) ?? null
  );
}

/** Corps de POST /api/purchase-orders/{id}/reject. */
export interface RejectPurchaseOrderRequest {
  reason: string;
}

/** Même borne que la validation du backend (@Size(max = 500)) pour le motif d'un refus. */
export const REJECTION_REASON_MAX_LENGTH = 500;

/** Actions proposées à l'écran sur un bon, selon son statut et le rôle de l'utilisateur connecté. */
export interface OrderActions {
  /** Modifier les lignes (ajout, quantité, retrait). */
  edit: boolean;
  delete: boolean;
  validate: boolean;
  submit: boolean;
  withdraw: boolean;
  approve: boolean;
  reject: boolean;
  cancel: boolean;
  receive: boolean;
  close: boolean;
  exportPdf: boolean;
}

/**
 * Actions à afficher pour ce bon et ce rôle : miroir des règles du serveur (entité PurchaseOrder et
 * SecurityConfig), réunies ici pour être testées cas par cas. Le serveur reste le seul juge : un bouton
 * affiché à tort recevrait un 403 ou un 409, et la page rechargerait le bon.
 * - Au-delà du seuil (approvalRequired), le magasinier soumet au lieu de valider ; le responsable valide
 *   directement (pour lui, valider = approuver).
 * - Soumettre et retirer sont ouverts aux deux rôles côté serveur, mais seul le magasinier en a l'usage :
 *   le responsable, lui, approuve ou refuse.
 * - Annuler un bon validé est réservé au responsable.
 */
export function availableActions(order: PurchaseOrderDetail, role: Role): OrderActions {
  const isResponsable = role === 'RESPONSABLE';
  const isDraft = order.status === 'DRAFT';
  const isPending = order.status === 'PENDING_APPROVAL';
  return {
    edit: isDraft,
    delete: isDraft,
    validate: isDraft && (!order.approvalRequired || isResponsable),
    submit: isDraft && order.approvalRequired && !isResponsable,
    withdraw: isPending && !isResponsable,
    approve: isPending && isResponsable,
    reject: isPending && isResponsable,
    cancel: order.status === 'VALIDATED' && isResponsable,
    receive: isReceivable(order.status),
    close: order.status === 'PARTIALLY_RECEIVED',
    exportPdf: isExportable(order.status),
  };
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
export const ORDER_QUANTITY_MAX = QUANTITY_MAX;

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

// --- Réception des livraisons ---

/** Une ligne du corps de POST /api/purchase-orders/{id}/receptions : ce qui est arrivé pour cette ligne. */
export interface ReceptionLineRequest {
  lineId: number;
  quantity: number;
}

/** Corps de POST /api/purchase-orders/{id}/receptions ; une ligne absente n'a rien reçu. */
export interface ReceptionRequest {
  lines: ReceptionLineRequest[];
}

/** Quantité saisie pour une ligne dans le dialogue de réception (null si le champ est vide). */
export interface ReceptionEntry {
  lineId: number;
  quantity: number | null;
}

/** Même règle que le backend : on ne réceptionne qu'un bon validé ou déjà reçu en partie. */
export function isReceivable(status: PurchaseOrderStatus): boolean {
  return status === 'VALIDATED' || status === 'PARTIALLY_RECEIVED';
}

/**
 * Même liste que le backend : un bon a un PDF dès qu'il a été validé (y compris reçu ou soldé).
 * Liste positive : un futur statut n'obtiendra pas de PDF par accident.
 */
export function isExportable(status: PurchaseOrderStatus): boolean {
  return (
    status === 'VALIDATED' || status === 'PARTIALLY_RECEIVED' || status === 'RECEIVED' || status === 'CLOSED'
  );
}

/** Vrai dès qu'une livraison a été enregistrée : c'est alors que les colonnes Reçu / Reste ont un sens. */
export function hasReception(order: PurchaseOrderDetail): boolean {
  return order.lines.some((line) => line.quantityReceived > 0);
}

/** Lignes encore attendues, les seules proposées à la réception. */
export function linesToReceive(order: PurchaseOrderDetail): PurchaseOrderLine[] {
  return order.lines.filter((line) => line.remainingQuantity > 0);
}

/**
 * Corps de la requête à partir des quantités saisies. Les lignes à 0 ou laissées vides ne sont pas
 * envoyées : le backend refuse une quantité nulle, et une ligne absente signifie « rien reçu ».
 */
export function buildReceptionRequest(entries: ReceptionEntry[]): ReceptionRequest {
  const lines = entries.filter(
    (entry): entry is ReceptionLineRequest => entry.quantity !== null && entry.quantity > 0,
  );
  return { lines };
}

/** Nombre total d'unités reçues dans cette réception (pour le résumé avant validation). */
export function receivedUnits(request: ReceptionRequest): number {
  return request.lines.reduce((total, line) => total + line.quantity, 0);
}

/**
 * Vrai si cette réception livre tout le reste du bon : il passera alors au statut « Reçu »
 * (sinon « Reçu partiellement »). Chaque ligne attendue doit être reçue en totalité.
 */
export function completesOrder(order: PurchaseOrderDetail, request: ReceptionRequest): boolean {
  const received = new Map(request.lines.map((line) => [line.lineId, line.quantity]));
  return linesToReceive(order).every((line) => received.get(line.id) === line.remainingQuantity);
}

// --- Retard de livraison (tableau de bord) ---

/** Durée d'un jour en millisecondes, pour convertir un écart entre deux dates en jours. */
const DAY_MS = 24 * 60 * 60 * 1000;

/**
 * Nombre de jours de retard d'une livraison prévue le `expectedDeliveryDate` ("YYYY-MM-DD") : 0 si la date
 * n'est pas dépassée. Les deux dates sont ramenées à minuit, heure locale : on compte des jours du calendrier,
 * pas des tranches de 24 h (Math.round absorbe l'heure gagnée ou perdue au changement d'heure).
 * Le backend décide seul si un bon est « en retard » (champ `late`) ; ce calcul ne sert qu'à l'affichage.
 */
export function daysLate(expectedDeliveryDate: string, today: Date = new Date()): number {
  const [year, month, day] = expectedDeliveryDate.split('-').map(Number);
  const expected = new Date(year, month - 1, day);
  const todayAtMidnight = new Date(today.getFullYear(), today.getMonth(), today.getDate());
  return Math.max(0, Math.round((todayAtMidnight.getTime() - expected.getTime()) / DAY_MS));
}

/**
 * Retard en toutes lettres, ex. « 3 jours de retard ». Si le backend signale un retard que le calcul local
 * ne voit pas encore (horloges décalées autour de minuit), on se contente d'« En retard ».
 */
export function daysLateLabel(days: number): string {
  if (days < 1) {
    return 'En retard';
  }
  return days === 1 ? '1 jour de retard' : `${days} jours de retard`;
}
