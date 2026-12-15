/**
 * Modèles de l'assistant IA, calqués exactement sur les DTO de /api/assistant (conception étape 8, §7.1),
 * et règles partagées par l'assistant et les rapports hebdomadaires : limites de la conversation,
 * délai côté navigateur, messages d'erreur.
 */
import { HttpErrorResponse } from '@angular/common/http';
import { TimeoutError } from 'rxjs';

import { getErrorMessage } from './api-error';
import { PurchaseOrderSummary } from './purchase-order';

/** Auteur d'un message de l'historique (mêmes valeurs que l'énumération du backend). */
export type AssistantRole = 'USER' | 'ASSISTANT';

export interface AssistantChatMessage {
  role: AssistantRole;
  content: string;
}

/** Identifiant d'un fournisseur d'IA (mêmes valeurs que AI_PROVIDER côté serveur). */
export type AiProvider = 'anthropic' | 'google-genai';

/**
 * Corps de POST /api/assistant/chat : la question et les derniers échanges réussis. Le fournisseur
 * d'IA n'y figure pas : c'est le responsable qui le choisit, pour tous, dans la page « Paramètres ».
 */
export interface AssistantChatRequest {
  message: string;
  history: AssistantChatMessage[];
}

/** Réponse de POST /api/assistant/chat. */
export interface AssistantChatResponse {
  /** Markdown restreint (titres, listes, gras), affiché par app-markdown-view. */
  reply: string;
  /** Brouillons préparés pendant cette question : le lien vient du serveur, jamais du texte du modèle. */
  draftOrders: PurchaseOrderSummary[];
  /** Libellés français des données consultées par l'assistant, dans l'ordre. */
  sources: string[];
  /** Réponse coupée faute de place : affichée avec la mention « Réponse incomplète ». */
  truncated: boolean;
  /** Fournisseur et modèle qui ont réellement répondu, affichés sous la réponse. */
  provider: AiProvider;
  model: string;
  /** Jetons de toute la question (appels d'outils compris) ; null si le fournisseur ne les a pas donnés. */
  inputTokens: number | null;
  /** Jetons produits, réflexion du modèle comprise ; null si inconnus. */
  outputTokens: number | null;
  /** Coût ESTIMÉ en dollars (la facture du fournisseur fait foi) ; null si le modèle n'a pas de prix configuré. */
  estimatedCostUsd: number | null;
}

/** Un fournisseur d'IA connu du serveur : utilisable seulement si sa clé API y est renseignée. */
export interface AssistantProviderInfo {
  id: AiProvider;
  /** Nom affiché (« Claude », « Gemini »), fourni par le serveur. */
  label: string;
  model: string;
  configured: boolean;
}

/**
 * Réponse de GET /api/assistant/status. `provider` et `model` désignent le fournisseur en vigueur
 * (choisi par le responsable dans « Paramètres ») ; `configured` vaut true dès qu'au moins un
 * fournisseur est utilisable ; `providers` liste tous les fournisseurs, avec ou sans clé.
 */
export interface AssistantStatus {
  configured: boolean;
  // Chaîne libre : si aucun fournisseur n'est configuré, le serveur renvoie AI_PROVIDER tel quel (même inconnu)
  provider: string;
  model: string;
  providers: AssistantProviderInfo[];
}

/** « Gemini (gemini-3.5-flash-lite) » : nom d'un fournisseur suivi de son modèle. */
export function providerDisplayName(
  provider: Pick<AssistantProviderInfo, 'label' | 'model'>,
): string {
  return `${provider.label} (${provider.model})`;
}

/**
 * Fournisseur en vigueur d'après le statut, ex. « Gemini (gemini-3.5-flash-lite) ». Le nom vient de la
 * liste des fournisseurs ; absent de la liste, le fournisseur est affiché par son identifiant.
 */
export function currentProviderName(status: AssistantStatus): string {
  const label = status.providers.find((provider) => provider.id === status.provider)?.label;
  return providerDisplayName({ label: label ?? status.provider, model: status.model });
}

// --- Limites de la conversation : mêmes valeurs que la validation du backend (§5) ---

/** Longueur maximale d'une question. */
export const QUESTION_MAX_LENGTH = 2000;
/** Nombre maximal de messages d'historique envoyés (5 échanges question / réponse). */
export const HISTORY_MAX_MESSAGES = 10;
/** Longueur maximale d'un message d'historique : une réponse plus longue est tronquée avant l'envoi. */
export const HISTORY_MESSAGE_MAX_LENGTH = 4000;

/**
 * Délai d'attente côté navigateur : au-dessus des 90 s du serveur (qui renvoie alors un message clair)
 * et sous les 120 s de nginx. Il ne sert donc que si le serveur ne répond plus du tout.
 */
export const AI_REQUEST_TIMEOUT_MS = 100_000;

/**
 * Qui a répondu, ex. « Claude · claude-opus-5-5 ». Le nom vient de la liste du statut ;
 * un fournisseur absent de la liste est affiché par son identifiant.
 */
export function answeredByLabel(
  providers: readonly AssistantProviderInfo[],
  response: Pick<AssistantChatResponse, 'provider' | 'model'>,
): string {
  const label = providers.find((provider) => provider.id === response.provider)?.label;
  return `${label ?? response.provider} · ${response.model}`;
}

/** Jetons au format belge : « 13 331 ». */
const TOKEN_FORMAT = new Intl.NumberFormat('fr-BE');
/** Coût avec deux chiffres significatifs : « 0,0018 », « 0,071 » (une estimation, pas une facture). */
const COST_FORMAT = new Intl.NumberFormat('fr-BE', { maximumSignificantDigits: 2 });

/**
 * Consommation d'une réponse, ex. « 13 331 + 876 jetons · ≈ 0,0018 $ ». Chaîne vide si les jetons sont
 * inconnus ; « coût inconnu » si le modèle n'a pas de prix configuré sur le serveur.
 */
export function usageLabel(
  response: Pick<AssistantChatResponse, 'inputTokens' | 'outputTokens' | 'estimatedCostUsd'>,
): string {
  if (response.inputTokens === null || response.outputTokens === null) {
    return '';
  }
  const tokens = `${TOKEN_FORMAT.format(response.inputTokens)} + ${TOKEN_FORMAT.format(response.outputTokens)} jetons`;
  const cost =
    response.estimatedCostUsd === null
      ? 'coût inconnu'
      : `≈ ${COST_FORMAT.format(response.estimatedCostUsd)} $`;
  return `${tokens} · ${cost}`;
}

// --- Messages d'erreur de l'IA ---

/** Le navigateur a abandonné l'attente (délai ci-dessus dépassé) : même conseil que le 504 du serveur. */
export const CLIENT_TIMEOUT_MESSAGE =
  "L'assistant n'a pas répondu à temps. Réessayez avec une question plus précise. " +
  'Si vous aviez demandé un bon, vérifiez la liste des brouillons.';

/**
 * Messages de secours si la réponse d'erreur n'a pas de corps JSON (page d'erreur d'un proxy, par exemple).
 * Normalement, le serveur envoie lui-même un message en français, affiché tel quel.
 */
const AI_FALLBACK_MESSAGES: Record<number, string> = {
  422: "L'assistant n'a pas pu répondre à cette demande. Reformulez-la.",
  502: "Le service d'IA a renvoyé une erreur. Réessayez dans un instant.",
  503: "L'assistant IA n'est pas configuré : renseignez la clé API dans le fichier .env, puis redémarrez l'application.",
  504: CLIENT_TIMEOUT_MESSAGE,
};

/** Message à afficher pour l'échec d'un appel à l'IA (question ou génération de rapport). */
export function aiErrorMessage(error: unknown): string {
  if (error instanceof TimeoutError) {
    return CLIENT_TIMEOUT_MESSAGE;
  }
  const hasServerMessage =
    error instanceof HttpErrorResponse && typeof error.error?.message === 'string';
  if (
    error instanceof HttpErrorResponse &&
    !hasServerMessage &&
    AI_FALLBACK_MESSAGES[error.status]
  ) {
    return AI_FALLBACK_MESSAGES[error.status];
  }
  return getErrorMessage(error);
}
