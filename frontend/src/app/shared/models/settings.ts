/**
 * Paramètres de gestion réglables par le responsable (page « Paramètres »), calqués exactement
 * sur le DTO de GET / PUT /api/settings. Ils s'appliquent immédiatement à toute l'application.
 */

/** Réponse de GET et PUT /api/settings. */
export interface Settings {
  /** Montant (€) au-delà duquel un bon doit être approuvé par un responsable. */
  approvalThreshold: number;
  /** Marge (jours) ajoutée au délai fournisseur pour le statut « À commander » : décide QUAND commander. */
  orderMarginDays: number;
  /** Jours de consommation couverts par une proposition de commande : décide COMBIEN commander. */
  coverageDays: number;
  /** Coefficient appliqué à la moyenne sur 30 jours pour signaler une hausse inhabituelle. */
  unusualConsumptionRatio: number;
  /** Date ISO de la dernière modification ; null si les valeurs d'origine n'ont jamais été modifiées. */
  updatedAt: string | null;
  /** Nom complet de l'auteur de la dernière modification ; null si jamais modifiées. */
  updatedByName: string | null;
}

/** Corps de PUT /api/settings : les quatre valeurs réglables, sans les informations de traçabilité. */
export type SettingsRequest = Pick<
  Settings,
  'approvalThreshold' | 'orderMarginDays' | 'coverageDays' | 'unusualConsumptionRatio'
>;

/** Bornes des paramètres : mêmes valeurs que la validation du backend (qui revalide de toute façon). */
export const SETTINGS_LIMITS = {
  APPROVAL_THRESHOLD_MIN: 0,
  APPROVAL_THRESHOLD_MAX: 1_000_000,
  APPROVAL_THRESHOLD_DECIMALS: 2,
  ORDER_MARGIN_DAYS_MIN: 0,
  ORDER_MARGIN_DAYS_MAX: 60,
  COVERAGE_DAYS_MIN: 1,
  COVERAGE_DAYS_MAX: 180,
  UNUSUAL_RATIO_MIN: 1.1,
  UNUSUAL_RATIO_MAX: 5,
  UNUSUAL_RATIO_DECIMALS: 2,
} as const;

/** Extrait d'une réponse les seules valeurs réglables (valeurs du formulaire, corps du PUT). */
export function toSettingsRequest(settings: Settings): SettingsRequest {
  const { approvalThreshold, orderMarginDays, coverageDays, unusualConsumptionRatio } = settings;
  return { approvalThreshold, orderMarginDays, coverageDays, unusualConsumptionRatio };
}

/**
 * Vrai si les valeurs saisies sont identiques aux valeurs enregistrées : le bouton « Enregistrer »
 * reste alors désactivé. Une comparaison des valeurs (et non l'état « modifié » du formulaire)
 * reconnaît aussi le cas où l'utilisateur a retapé la valeur d'origine.
 */
export function sameSettings(
  saved: SettingsRequest,
  edited: { [K in keyof SettingsRequest]: number | null },
): boolean {
  return (Object.keys(saved) as (keyof SettingsRequest)[]).every(
    (key) => saved[key] === edited[key],
  );
}
