/**
 * Modèles liés à la prévision des ruptures, calqués exactement sur le DTO de GET /api/forecasts.
 * Tous les calculs (consommations, date de rupture, statut) sont faits par le backend : le front
 * se contente de les afficher, de les compter et de les filtrer.
 */

/** Niveau d'urgence d'un produit (mêmes valeurs que l'énumération du backend). */
export type ForecastStatus = 'OUT_OF_STOCK' | 'CRITICAL' | 'TO_ORDER' | 'OK';

/** Libellés français des statuts, utilisés partout où un statut est affiché. */
export const FORECAST_STATUS_LABELS: Record<ForecastStatus, string> = {
  OUT_OF_STOCK: 'En rupture',
  CRITICAL: 'Critique',
  TO_ORDER: 'À commander',
  OK: 'OK',
};

/**
 * Variante de pastille (styles.scss) de chaque statut : du rouge plein pour la rupture au neutre pour OK,
 * pour que l'urgence se lise d'un coup d'œil tout en restant distinguable sans la couleur (libellé).
 * Partagée par la page « Prévisions » et le tableau de bord.
 */
export const FORECAST_STATUS_BADGES: Record<ForecastStatus, string> = {
  OUT_OF_STOCK: 'badge--error-strong',
  CRITICAL: 'badge--error',
  TO_ORDER: 'badge--warning',
  OK: '',
};

export interface Forecast {
  productId: number;
  sku: string;
  name: string;
  unit: string;
  currentStock: number;
  minThreshold: number;
  supplierName: string;
  /** Délai de livraison du fournisseur, en jours. */
  leadTimeDays: number;
  /** Sorties des 30 derniers jours ÷ 30 (2 décimales). */
  averageDailyConsumption: number;
  /** Même calcul sur les 7 derniers jours : sert à repérer une hausse inhabituelle. */
  recentDailyConsumption: number;
  /**
   * Stock actuel ÷ consommation moyenne, arrondi vers le bas au dixième ; 0 si le stock est à 0,
   * null si aucune consommation et stock > 0.
   */
  daysUntilStockout: number | null;
  /**
   * Aujourd'hui + partie entière de daysUntilStockout, au format "YYYY-MM-DD" ; date du jour
   * si le stock est à 0, null si aucune consommation et stock > 0.
   */
  estimatedStockoutDate: string | null;
  status: ForecastStatus;
  /**
   * Vrai si la consommation des 7 derniers jours dépasse le coefficient de hausse inhabituelle
   * × la moyenne sur 30 jours (coefficient réglable dans « Paramètres », voir Settings).
   */
  unusualConsumption: boolean;
}

/** Filtre de la page : « À traiter » masque les produits au statut OK. */
export type ForecastScope = 'TO_PROCESS' | 'ALL';

/** Compteurs affichés en tête de la page. */
export interface ForecastCounters {
  outOfStock: number;
  critical: number;
  toOrder: number;
  unusual: number;
}

/**
 * Filtre côté client : l'API renvoie déjà la liste complète triée par urgence,
 * il suffit donc d'en retirer les produits sans problème, sans changer l'ordre.
 */
export function filterForecasts(forecasts: Forecast[], scope: ForecastScope): Forecast[] {
  return scope === 'ALL' ? forecasts : forecasts.filter((forecast) => forecast.status !== 'OK');
}

/**
 * Compte chaque statut à traiter. Une hausse inhabituelle est comptée à part car elle peut
 * toucher un produit de n'importe quel statut (même OK).
 */
export function countForecasts(forecasts: Forecast[]): ForecastCounters {
  const countStatus = (status: ForecastStatus) =>
    forecasts.filter((f) => f.status === status).length;
  return {
    outOfStock: countStatus('OUT_OF_STOCK'),
    critical: countStatus('CRITICAL'),
    toOrder: countStatus('TO_ORDER'),
    unusual: forecasts.filter((f) => f.unusualConsumption).length,
  };
}

/**
 * Délai avant rupture en toutes lettres. On garde la partie entière des jours, comme le backend
 * pour calculer la date : le texte « dans X jours » concorde ainsi toujours avec la date affichée.
 */
export function stockoutDelayLabel(forecast: Forecast): string {
  if (forecast.status === 'OUT_OF_STOCK') {
    return "Aujourd'hui";
  }
  if (forecast.daysUntilStockout === null) {
    return 'Pas de consommation';
  }
  const days = Math.floor(forecast.daysUntilStockout);
  if (days < 1) {
    return "dans moins d'un jour";
  }
  return days === 1 ? 'dans 1 jour' : `dans ${days} jours`;
}
