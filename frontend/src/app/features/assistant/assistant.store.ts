import { computed, inject, Injectable, signal } from '@angular/core';
import { Subscription } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import {
  aiErrorMessage,
  AssistantChatMessage,
  AssistantChatResponse,
  HISTORY_MAX_MESSAGES,
  HISTORY_MESSAGE_MAX_LENGTH,
  QUESTION_MAX_LENGTH,
} from '../../shared/models/assistant';
import { AssistantService } from './assistant.service';

/** Champs communs à tous les échanges : la question posée et un identifiant (suivi dans la liste). */
interface ExchangeBase {
  id: number;
  question: string;
}

/**
 * Un échange de la conversation : une question et, selon où on en est, rien encore (en attente),
 * la réponse de l'assistant, ou le message d'erreur à afficher.
 */
export type ChatExchange =
  | (ExchangeBase & { state: 'pending' })
  | (ExchangeBase & { state: 'answered'; response: AssistantChatResponse })
  | (ExchangeBase & { state: 'failed'; error: string });

/**
 * Conversation avec l'assistant IA. Le serveur ne garde rien (ADR 0002) : c'est ici que vit l'historique,
 * et c'est le SEUL endroit qui applique les limites du contrat (§5) — question de 2 000 caractères au plus,
 * 10 derniers messages, 4 000 caractères par message, échanges en erreur exclus.
 *
 * Service racine : la conversation survit à une navigation (ouvrir un brouillon puis revenir), et une
 * question en cours continue même si l'on quitte la page. Elle disparaît au rechargement ou si un autre
 * utilisateur se connecte.
 *
 * Le fournisseur d'IA n'est pas choisi ici : le serveur utilise celui fixé par le responsable
 * dans « Paramètres ». S'il change en cours de conversation, l'historique reste valable (ce n'est que du texte).
 */
@Injectable({ providedIn: 'root' })
export class AssistantStore {
  private readonly assistantService = inject(AssistantService);
  private readonly authService = inject(AuthService);

  private readonly items = signal<ChatExchange[]>([]);
  private nextId = 1;
  /** Utilisateur à qui appartient la conversation affichée. */
  private owner: string | null = null;
  /** Question en cours, coupée si la conversation est effacée avant la réponse. */
  private request: Subscription | null = null;

  readonly exchanges = this.items.asReadonly();
  /** Une question attend sa réponse : une seule à la fois (pas de double envoi). */
  readonly pending = computed(() => this.items().some((exchange) => exchange.state === 'pending'));

  /**
   * Pose une question. Refusée (renvoie false) si une question est déjà en cours, ou si le texte
   * est vide ou trop long : la page désactive déjà l'envoi, ce contrôle est la dernière barrière.
   */
  ask(question: string): boolean {
    const text = question.trim();
    if (this.pending() || text === '' || text.length > QUESTION_MAX_LENGTH) {
      return false;
    }
    // L'historique est calculé AVANT d'ajouter la question : il ne contient que des échanges terminés.
    const history = buildHistory(this.items());
    const id = this.nextId++;
    this.items.update((items) => [...items, { id, question: text, state: 'pending' }]);
    this.request = this.assistantService.chat({ message: text, history }).subscribe({
      next: (response) => this.replace({ id, question: text, state: 'answered', response }),
      error: (error: unknown) =>
        this.replace({ id, question: text, state: 'failed', error: aiErrorMessage(error) }),
    });
    return true;
  }

  /** Repose une question en erreur : l'échange raté disparaît et la question repart en fin de conversation. */
  retry(exchange: ChatExchange): boolean {
    if (this.pending()) {
      return false;
    }
    this.items.update((items) => items.filter((item) => item.id !== exchange.id));
    return this.ask(exchange.question);
  }

  /** « Nouvelle conversation » : efface tout et abandonne la question en cours. */
  reset(): void {
    this.request?.unsubscribe();
    this.request = null;
    this.items.set([]);
  }

  /**
   * Appelé à l'ouverture de la page : la conversation d'un utilisateur ne doit pas s'afficher pour
   * le suivant (déconnexion puis connexion d'un collègue sur le même poste).
   */
  ensureOwner(): void {
    const username = this.authService.currentUser()?.username ?? null;
    if (username !== this.owner) {
      this.reset();
      this.owner = username;
    }
  }

  private replace(updated: ChatExchange): void {
    this.items.update((items) => items.map((item) => (item.id === updated.id ? updated : item)));
  }
}

/**
 * Historique envoyé avec une question : les échanges réussis, dans l'ordre, chacun donnant un message
 * USER puis un message ASSISTANT ; seuls les HISTORY_MAX_MESSAGES derniers sont gardés.
 * Ce nombre étant pair, l'historique commence toujours par USER et alterne, comme l'exige le serveur.
 * Une réponse vide est écartée : le serveur refuserait un message d'historique vide.
 */
export function buildHistory(exchanges: readonly ChatExchange[]): AssistantChatMessage[] {
  return exchanges
    .flatMap((exchange): AssistantChatMessage[] =>
      exchange.state === 'answered' && exchange.response.reply.trim() !== ''
        ? [
            { role: 'USER', content: truncateForHistory(exchange.question) },
            { role: 'ASSISTANT', content: truncateForHistory(exchange.response.reply) },
          ]
        : [],
    )
    .slice(-HISTORY_MAX_MESSAGES);
}

/** Une réponse trop longue pour l'historique est coupée à 3 999 caractères suivis de « … » (4 000 au total). */
export function truncateForHistory(text: string): string {
  return text.length > HISTORY_MESSAGE_MAX_LENGTH
    ? text.slice(0, HISTORY_MESSAGE_MAX_LENGTH - 1) + '…'
    : text;
}
