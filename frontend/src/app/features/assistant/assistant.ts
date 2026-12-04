import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatTooltipModule } from '@angular/material/tooltip';
import { RouterLink } from '@angular/router';
import { map } from 'rxjs';

import { MarkdownView } from '../../shared/components/markdown-view/markdown-view';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import {
  AiProvider,
  answeredByLabel,
  AssistantChatResponse,
  AssistantStatus,
  QUESTION_MAX_LENGTH,
} from '../../shared/models/assistant';
import { toPlainText } from '../../shared/utils/markdown-lite';
import { notBlank } from '../../shared/validators/not-blank';
import { AssistantService } from './assistant.service';
import { AssistantStore, ChatExchange } from './assistant.store';

/** Message de l'attente, affiché dans la bulle et annoncé aux lecteurs d'écran. */
const THINKING_MESSAGE = "L'assistant consulte les données…";

/** Infobulle d'un fournisseur d'IA dont la clé API n'est pas renseignée (bouton désactivé). */
const PROVIDER_NOT_CONFIGURED_HINT = 'Clé API absente (fichier .env)';

/** Questions proposées quand la conversation est vide : un clic les envoie directement. */
const SUGGESTIONS = [
  'Quels produits dois-je commander cette semaine ?',
  'Quelles livraisons sont en retard ?',
  'Y a-t-il des consommations inhabituelles ?',
  'Explique-moi les quantités du dernier brouillon',
  'Prépare un bon de commande pour le fournisseur le plus urgent',
];

/**
 * Page « Assistant IA » (deux rôles) : questions en langage naturel sur le stock, les prévisions et
 * les commandes. La conversation et les appels au serveur sont dans AssistantStore ; la page n'affiche
 * que l'état (statut de l'assistant, choix du fournisseur d'IA, échanges, saisie).
 *
 * Accessibilité : la liste des échanges n'est pas une zone « live » (elle relirait tout l'historique) ;
 * une zone invisible permanente (`announcement`) annonce le début de l'attente puis la dernière réponse
 * (une zone live insérée avec son texte est souvent ignorée par les lecteurs d'écran). Une erreur est
 * annoncée par sa bulle (role="alert"). Après une réponse, le focus revient dans le champ de saisie.
 */
@Component({
  selector: 'app-assistant',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatButtonToggleModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressSpinnerModule,
    MatTooltipModule,
    EmptyState,
    ErrorState,
    LoadingState,
    MarkdownView,
    PageHeader,
  ],
  templateUrl: './assistant.html',
  styleUrl: './assistant.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Assistant {
  private readonly assistantService = inject(AssistantService);
  private readonly store = inject(AssistantStore);
  private readonly injector = inject(Injector);

  private readonly questionField = viewChild<ElementRef<HTMLTextAreaElement>>('questionField');
  private readonly conversation = viewChild<ElementRef<HTMLElement>>('conversation');

  readonly suggestions = SUGGESTIONS;
  readonly thinkingMessage = THINKING_MESSAGE;
  readonly maxLength = QUESTION_MAX_LENGTH;
  readonly providerNotConfiguredHint = PROVIDER_NOT_CONFIGURED_HINT;

  readonly status = signal<AssistantStatus | null>(null);
  readonly statusError = signal<string | null>(null);
  /** Fournisseur d'IA choisi (Claude ou Gemini), envoyé avec chaque question. */
  readonly provider = this.store.provider;
  /** Modèle du fournisseur choisi, affiché discrètement sous le sélecteur. */
  readonly selectedModel = computed(
    () =>
      this.status()?.providers.find((provider) => provider.id === this.provider())?.model ?? null,
  );

  readonly exchanges = this.store.exchanges;
  readonly pending = this.store.pending;

  /** Mêmes règles que le serveur : obligatoire, non blanche, 2 000 caractères au plus. */
  readonly question = new FormControl('', {
    nonNullable: true,
    validators: [Validators.required, notBlank, Validators.maxLength(QUESTION_MAX_LENGTH)],
  });
  readonly questionLength = toSignal(this.question.valueChanges.pipe(map((text) => text.length)), {
    initialValue: 0,
  });

  /** Texte lu par les lecteurs d'écran : l'attente quand une question part, puis la réponse. */
  readonly announcement = computed(() => {
    const last = this.exchanges().at(-1);
    if (last?.state === 'pending') {
      return THINKING_MESSAGE;
    }
    return last?.state === 'answered'
      ? `Réponse de l'assistant : ${toPlainText(last.response.reply)}`
      : '';
  });

  constructor() {
    this.store.ensureOwner();
    this.loadStatus();

    // Pendant une question, le champ est désactivé (une question à la fois). Après chaque changement,
    // le dernier échange est amené à l'écran et, la réponse arrivée, le focus revient dans le champ.
    effect(() => {
      const pending = this.pending();
      this.exchanges();
      untracked(() => {
        if (pending) {
          this.question.disable();
        } else {
          this.question.enable();
        }
        afterNextRender(() => this.revealLatest(!pending), { injector: this.injector });
      });
    });
  }

  loadStatus(): void {
    this.status.set(null);
    this.statusError.set(null);
    this.assistantService.getStatus().subscribe({
      next: (status) => {
        this.store.initProvider(status);
        this.status.set(status);
      },
      error: (error: unknown) => this.statusError.set(getErrorMessage(error)),
    });
  }

  /** Envoie la question saisie ; le champ n'est vidé que si elle est réellement partie. */
  send(): void {
    if (this.question.valid && this.store.ask(this.question.value)) {
      this.question.reset();
    }
  }

  /** Entrée envoie ; Maj+Entrée insère un retour à la ligne (comportement par défaut, non intercepté). */
  sendOnEnter(event: Event): void {
    const keyboardEvent = event as KeyboardEvent;
    // Pendant une saisie avec méthode d'entrée (accents composés…), Entrée valide le caractère, pas la question.
    if (keyboardEvent.shiftKey || keyboardEvent.isComposing) {
      return;
    }
    keyboardEvent.preventDefault();
    this.send();
  }

  selectProvider(provider: AiProvider): void {
    this.store.selectProvider(provider);
  }

  /** Mention discrète sous une réponse : « Claude · claude-opus-5-5 ». */
  answeredBy(response: AssistantChatResponse): string {
    return answeredByLabel(this.status()?.providers ?? [], response);
  }

  askSuggestion(suggestion: string): void {
    this.store.ask(suggestion);
  }

  retry(exchange: ChatExchange): void {
    this.store.retry(exchange);
  }

  newConversation(): void {
    this.store.reset();
    this.question.reset();
  }

  /**
   * Fait défiler jusqu'au début du dernier échange (la question, puis l'attente ou la réponse, qui se lit
   * depuis son début) et, si demandé, remet le focus dans le champ de saisie.
   * `scrollIntoView?.` : la méthode n'existe pas dans l'environnement de test (jsdom).
   */
  private revealLatest(focusField: boolean): void {
    const exchanges = this.conversation()?.nativeElement.children;
    exchanges?.[exchanges.length - 1]?.scrollIntoView?.({ block: 'start' });
    if (focusField) {
      // preventScroll : le champ est toujours visible (collé en bas), le défilement ci-dessus doit rester.
      this.questionField()?.nativeElement.focus({ preventScroll: true });
    }
  }
}
