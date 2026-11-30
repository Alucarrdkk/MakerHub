/**
 * Modèles du tableau de bord, calqués exactement sur le DTO de GET /api/dashboard.
 * Le backend fait tous les comptes et toutes les sélections (produits les plus urgents, bons en cours
 * ou en retard) : le front décide seulement de la présentation des compteurs.
 */
import { Forecast } from './forecast';
import { PurchaseOrderSummary } from './purchase-order';
import { Role } from './user';

export interface DashboardCounters {
  outOfStock: number;
  critical: number;
  toOrder: number;
  draftOrders: number;
  /** Bons soumis qui attendent la décision d'un responsable (même valeur pour les deux rôles). */
  pendingApprovalOrders: number;
  /** Bons validés ou reçus partiellement : une livraison est encore attendue. */
  ordersAwaitingDelivery: number;
  lateDeliveries: number;
  unreadNotifications: number;
}

/** Réponse de GET /api/dashboard. */
export interface DashboardOverview {
  counters: DashboardCounters;
  /**
   * Produits à traiter (tout statut sauf OK : en rupture, critiques et à commander), du plus urgent
   * au moins urgent (10 au plus). Malgré son nom, ce champ ne se limite pas au statut CRITICAL : le panneau
   * s'intitule donc « Produits à traiter », comme le filtre de la page « Prévisions ».
   */
  criticalProducts: Forecast[];
  /** Bons validés ou reçus partiellement, par date de livraison prévue. */
  ordersInProgress: PurchaseOrderSummary[];
  lateDeliveries: PurchaseOrderSummary[];
}

/**
 * Couleur d'un compteur quand il demande une action, reprise des pastilles (styles.scss) :
 * rouge plein pour ce qui est déjà en défaut, rouge clair pour l'urgent, ambre pour « à faire », bleu pour le suivi.
 */
export type CounterTone = 'error-strong' | 'error' | 'warning' | 'primary';

/** Une carte-compteur du tableau de bord, qui mène à l'écran où traiter ce qu'elle compte. */
export interface CounterCard {
  key: keyof DashboardCounters;
  label: string;
  icon: string;
  route: string;
  /** Paramètres d'URL de l'écran cible (ex. filtre de statut de la liste des bons) ; absents si inutiles. */
  queryParams?: Record<string, string>;
  tone: CounterTone;
}

/** Cartes communes aux deux rôles, de la plus urgente à la moins urgente pour le stock, puis le suivi des commandes. */
const COUNTER_CARDS: CounterCard[] = [
  {
    key: 'outOfStock',
    label: 'En rupture',
    icon: 'block',
    route: '/forecasts',
    tone: 'error-strong',
  },
  { key: 'critical', label: 'Critiques', icon: 'warning', route: '/forecasts', tone: 'error' },
  {
    key: 'toOrder',
    label: 'À commander',
    icon: 'add_shopping_cart',
    route: '/forecasts',
    tone: 'warning',
  },
  {
    key: 'draftOrders',
    label: 'Brouillons à valider',
    icon: 'edit_note',
    route: '/orders',
    tone: 'primary',
  },
  {
    key: 'ordersAwaitingDelivery',
    label: 'En attente de livraison',
    icon: 'local_shipping',
    route: '/orders',
    tone: 'primary',
  },
  {
    key: 'lateDeliveries',
    label: 'Livraisons en retard',
    icon: 'schedule',
    route: '/orders',
    tone: 'error-strong',
  },
];

/** Les bons à approuver s'ouvrent directement dans la liste filtrée sur ce statut. */
const PENDING_APPROVAL_LINK = { route: '/orders', queryParams: { status: 'PENDING_APPROVAL' } };

/**
 * Responsable : c'est lui qui décide, la carte est donc mise en évidence (ton « à faire ») et placée
 * en tête des cartes achats.
 */
const APPROVAL_CARD_FOR_RESPONSABLE: CounterCard = {
  key: 'pendingApprovalOrders',
  label: 'Bons à approuver',
  icon: 'pending_actions',
  tone: 'warning',
  ...PENDING_APPROVAL_LINK,
};

/** Magasinier : simple suivi de ses demandes, après ses brouillons. */
const APPROVAL_CARD_FOR_MAGASINIER: CounterCard = {
  key: 'pendingApprovalOrders',
  label: "En attente d'approbation",
  icon: 'pending_actions',
  tone: 'primary',
  ...PENDING_APPROVAL_LINK,
};

/**
 * Cartes du tableau de bord pour ce rôle : les cartes communes, plus celle des bons à approuver, placée
 * avant « Brouillons à valider » pour le responsable et juste après pour le magasinier.
 * Sans rôle connu (session en cours de restauration), présentation du magasinier : rien n'est mis en avant.
 */
export function counterCardsFor(role: Role | undefined): CounterCard[] {
  const isResponsable = role === 'RESPONSABLE';
  const draftsIndex = COUNTER_CARDS.findIndex((card) => card.key === 'draftOrders');
  const insertAt = isResponsable ? draftsIndex : draftsIndex + 1;
  const approvalCard = isResponsable ? APPROVAL_CARD_FOR_RESPONSABLE : APPROVAL_CARD_FOR_MAGASINIER;
  return [...COUNTER_CARDS.slice(0, insertAt), approvalCard, ...COUNTER_CARDS.slice(insertAt)];
}

/**
 * Classe CSS d'un compteur : coloré seulement s'il compte quelque chose. Un zéro reste neutre,
 * pour que le regard aille directement aux compteurs qui demandent une action.
 */
export function counterClass(card: CounterCard, value: number): string {
  return value > 0 ? `counter--${card.tone}` : '';
}
