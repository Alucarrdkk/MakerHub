/**
 * Modèles du tableau de bord, calqués exactement sur le DTO de GET /api/dashboard.
 * Le backend fait tous les comptes et toutes les sélections (produits les plus urgents, bons en cours
 * ou en retard) : le front décide seulement de la présentation des compteurs.
 */
import { Forecast } from './forecast';
import { PurchaseOrderSummary } from './purchase-order';

export interface DashboardCounters {
  outOfStock: number;
  critical: number;
  toOrder: number;
  draftOrders: number;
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
  tone: CounterTone;
}

/** Cartes affichées, de la plus urgente à la moins urgente pour le stock, puis le suivi des commandes. */
export const COUNTER_CARDS: CounterCard[] = [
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

/**
 * Classe CSS d'un compteur : coloré seulement s'il compte quelque chose. Un zéro reste neutre,
 * pour que le regard aille directement aux compteurs qui demandent une action.
 */
export function counterClass(card: CounterCard, value: number): string {
  return value > 0 ? `counter--${card.tone}` : '';
}
