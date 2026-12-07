import { AiProvider, AssistantProviderInfo, providerDisplayName } from './assistant';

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
  /**
   * Fournisseur d'IA en vigueur (Claude ou Gemini) pour l'assistant et le rapport hebdomadaire :
   * choisi par le responsable pour toute l'application.
   * Seule exception au type : sans aucune clé API et avec un AI_PROVIDER inconnu, le serveur renvoie la valeur
   * brute d'AI_PROVIDER. Aucune option n'est alors cochée, et l'enregistrement la renvoie telle quelle (acceptée).
   */
  aiProvider: AiProvider;
  /**
   * Fournisseur choisi par le responsable mais dont la clé API a été retirée du serveur : aiProvider le
   * remplace en attendant. null si le choix est utilisable, ou si rien n'a été choisi.
   */
  unavailableAiChoice: AiProvider | null;
  /** Date ISO de la dernière modification ; null si les valeurs d'origine n'ont jamais été modifiées. */
  updatedAt: string | null;
  /** Nom complet de l'auteur de la dernière modification ; null si jamais modifiées. */
  updatedByName: string | null;
}

/** Corps de PUT /api/settings : les valeurs réglables, sans les informations de traçabilité. */
export type SettingsRequest = Pick<
  Settings,
  | 'approvalThreshold'
  | 'orderMarginDays'
  | 'coverageDays'
  | 'unusualConsumptionRatio'
  | 'aiProvider'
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

/** Nom d'un des paramètres réglables (nom du champ du formulaire). */
export type SettingKey = keyof SettingsRequest;

/** Paramètres chiffrés, saisis dans un champ numérique : leur exemple est calculé par settingExample. */
export type NumericSettingKey = Exclude<SettingKey, 'aiProvider'>;

/** Erreurs de validation que peut porter un champ de la page « Paramètres ». */
type SettingError = 'required' | 'integer' | 'maxDecimals' | 'min' | 'max';

/** Ordre de priorité : on n'affiche qu'un message, celui qui aide le plus à corriger la saisie. */
const ERROR_PRIORITY: SettingError[] = ['required', 'integer', 'maxDecimals', 'min', 'max'];

const L = SETTINGS_LIMITS;

/**
 * Messages d'erreur, une phrase complète par paramètre et par cas : on dit ce qui ne va pas, la limite
 * à respecter et, quand c'est utile, pourquoi elle existe. Un cas absent ne peut pas se produire
 * (ex. « entier » pour un montant).
 */
const ERROR_MESSAGES: Record<SettingKey, Partial<Record<SettingError, string>>> = {
  approvalThreshold: {
    required: 'Indiquez un montant : au-delà, un bon devra être approuvé par un responsable.',
    maxDecimals: 'Le montant ne peut avoir que 2 chiffres après la virgule (les centimes).',
    min: 'Le seuil ne peut pas être négatif. Indiquez 0 pour faire approuver tous les bons.',
    max: `Le seuil ne peut pas dépasser ${euros(L.APPROVAL_THRESHOLD_MAX)}.`,
  },
  orderMarginDays: {
    required: 'Indiquez une marge en jours. Indiquez 0 pour commander au dernier moment.',
    integer: 'La marge se compte en jours entiers, sans virgule.',
    min: 'La marge ne peut pas être négative. Indiquez 0 pour ne prendre aucune marge.',
    max: `La marge ne peut pas dépasser ${days(L.ORDER_MARGIN_DAYS_MAX)}.`,
  },
  coverageDays: {
    required: 'Indiquez combien de jours de consommation une commande doit couvrir.',
    integer: 'La couverture se compte en jours entiers, sans virgule.',
    min: `La couverture doit être d'au moins ${days(L.COVERAGE_DAYS_MIN)}.`,
    max: `La couverture ne peut pas dépasser ${days(L.COVERAGE_DAYS_MAX)} (environ six mois).`,
  },
  unusualConsumptionRatio: {
    required: 'Indiquez un coefficient, par exemple 1,5.',
    maxDecimals: 'Le coefficient ne peut avoir que 2 chiffres après la virgule (par exemple 1,25).',
    min:
      `Le coefficient doit être d'au moins ${ratio(L.UNUSUAL_RATIO_MIN)} : ` +
      'en dessous, la moindre variation serait signalée comme une hausse.',
    max:
      `Le coefficient ne peut pas dépasser ${ratio(L.UNUSUAL_RATIO_MAX)} : ` +
      'au-delà, presque aucune hausse ne serait signalée.',
  },
  aiProvider: {
    required: "Choisissez le fournisseur d'IA qui rédigera les réponses et les rapports.",
  },
};

/**
 * Message d'erreur à afficher sous un champ, ou null si le champ est valide.
 * `errors` est la propriété `errors` du contrôle Angular (clés des validateurs en échec).
 */
export function settingErrorMessage(
  key: SettingKey,
  errors: Record<string, unknown> | null,
): string | null {
  if (!errors) {
    return null;
  }
  const error = ERROR_PRIORITY.find((candidate) => candidate in errors);
  return (error && ERROR_MESSAGES[key][error]) ?? null;
}

/** Délai fournisseur fictif utilisé dans les exemples : le même pour les deux réglages en jours. */
const EXAMPLE_LEAD_TIME_DAYS = 5;
/** Consommation moyenne fictive utilisée dans l'exemple de la hausse inhabituelle. */
const EXAMPLE_DAILY_CONSUMPTION = 4;

/**
 * Exemple chiffré qui suit la valeur saisie : il traduit le réglage en conséquence concrète.
 * `value` doit être une valeur valide (la page n'affiche pas d'exemple pour une saisie en erreur).
 */
export function settingExample(key: NumericSettingKey, value: number): string {
  switch (key) {
    case 'approvalThreshold':
      return value === 0
        ? 'Avec 0 € : tout bon de commande doit être approuvé par un responsable.'
        : `Avec ${euros(value)} : un bon de ${euros(value)} ou moins est validé directement par le ` +
            "magasinier ; un bon plus cher attend l'accord d'un responsable.";
    case 'orderMarginDays':
      return (
        `Exemple : pour un fournisseur qui livre en ${days(EXAMPLE_LEAD_TIME_DAYS)}, un produit passe ` +
        `« À commander » dès qu'il ne lui reste que ${days(EXAMPLE_LEAD_TIME_DAYS + value)} de stock.`
      );
    case 'coverageDays':
      return (
        `Exemple : pour un fournisseur qui livre en ${days(EXAMPLE_LEAD_TIME_DAYS)}, la quantité ` +
        `proposée correspond à ${days(EXAMPLE_LEAD_TIME_DAYS + value)} de consommation, plus le seuil ` +
        'minimum, moins le stock et ce qui est déjà commandé.'
      );
    case 'unusualConsumptionRatio':
      return (
        `Exemple : pour un produit consommé ${EXAMPLE_DAILY_CONSUMPTION} fois par jour en moyenne, une ` +
        `hausse est signalée si la dernière semaine dépasse ${decimal(EXAMPLE_DAILY_CONSUMPTION * value, 1)} ` +
        'par jour.'
      );
  }
}

/** Exemple du réglage « Fournisseur d'IA » : il nomme le fournisseur et le modèle choisis. */
export function aiProviderExample(provider: AssistantProviderInfo): string {
  return `Les réponses et les rapports seront rédigés par ${providerDisplayName(provider)}.`;
}

/**
 * Avertissement quand le fournisseur choisi n'a plus de clé API : sans lui, le remplacement serait
 * silencieux. Il dit qui peut agir (l'administrateur de l'installation, qui a accès au serveur) et
 * prévient qu'un enregistrement fera du fournisseur de remplacement le nouveau choix.
 */
export function unavailableAiChoiceWarning(chosenLabel: string, replacementLabel: string): string {
  return (
    `${chosenLabel} avait été choisi, mais sa clé API n'est plus installée sur le serveur : en attendant, ` +
    `les réponses et les rapports sont rédigés par ${replacementLabel}. Demandez à l'administrateur de ` +
    `l'installation de remettre la clé. Si vous enregistrez cette page, ${replacementLabel} deviendra le ` +
    'fournisseur choisi.'
  );
}

/** « 0 jour », « 1 jour », « 7 jours » : pluriel à partir de 2, comme en français. */
function days(count: number): string {
  return `${count} ${count >= 2 ? 'jours' : 'jour'}`;
}

/** « 500 € », « 1 000 000 € », « 499,99 € » : centimes affichés seulement s'il y en a. */
function euros(amount: number): string {
  return `${decimal(amount, Number.isInteger(amount) ? 0 : 2)} €`;
}

/** Coefficient toujours écrit avec 2 décimales, comme dans le champ : « 1,10 », « 5,00 ». */
function ratio(value: number): string {
  return value.toLocaleString('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

/** Nombre à la française (virgule décimale, espace des milliers) avec au plus `maxDigits` décimales. */
function decimal(value: number, maxDigits: number): string {
  return value.toLocaleString('fr-FR', { maximumFractionDigits: maxDigits });
}

/** Extrait d'une réponse les seules valeurs réglables (valeurs du formulaire, corps du PUT). */
export function toSettingsRequest(settings: Settings): SettingsRequest {
  const { approvalThreshold, orderMarginDays, coverageDays, unusualConsumptionRatio, aiProvider } =
    settings;
  return { approvalThreshold, orderMarginDays, coverageDays, unusualConsumptionRatio, aiProvider };
}

/**
 * Vrai si les valeurs saisies sont identiques aux valeurs enregistrées : le bouton « Enregistrer »
 * reste alors désactivé. Une comparaison des valeurs (et non l'état « modifié » du formulaire)
 * reconnaît aussi le cas où l'utilisateur a retapé la valeur d'origine.
 */
export function sameSettings(
  saved: SettingsRequest,
  edited: { [K in SettingKey]: SettingsRequest[K] | null },
): boolean {
  return (Object.keys(saved) as SettingKey[]).every((key) => saved[key] === edited[key]);
}
