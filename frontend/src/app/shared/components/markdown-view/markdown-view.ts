import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { parseMarkdown } from '../../utils/markdown-lite';

/**
 * Affiche un texte en Markdown restreint (réponse de l'assistant, rapport hebdomadaire).
 * Sécurité : le texte est d'abord découpé en blocs par parseMarkdown, puis chaque morceau est affiché
 * par interpolation {{ }}, qui échappe tout. Aucun innerHTML : du HTML renvoyé par l'IA reste du texte.
 *
 * Chaque segment est dans sa propre balise (<strong> ou <span>) : les retours à la ligne du gabarit,
 * seuls entre deux balises, sont supprimés par Angular et n'ajoutent donc aucune espace dans la phrase.
 */
@Component({
  selector: 'app-markdown-view',
  imports: [NgTemplateOutlet],
  template: `
    <ng-template #inline let-segments>
      @for (segment of segments; track $index) {
        @if (segment.bold) {
          <strong>{{ segment.text }}</strong>
        } @else {
          <span>{{ segment.text }}</span>
        }
      }
    </ng-template>
    @for (block of blocks(); track $index) {
      @if (block.kind === 'heading') {
        @if (block.level === 2) {
          <h2 class="md-heading md-heading--2">
            <ng-container *ngTemplateOutlet="inline; context: { $implicit: block.segments }" />
          </h2>
        } @else {
          <h3 class="md-heading md-heading--3">
            <ng-container *ngTemplateOutlet="inline; context: { $implicit: block.segments }" />
          </h3>
        }
      } @else if (block.kind === 'list') {
        <ul class="md-list">
          @for (item of block.items; track $index) {
            <li>
              <ng-container *ngTemplateOutlet="inline; context: { $implicit: item.segments }" />
              @if (item.children.length > 0) {
                <ul class="md-list md-list--nested">
                  @for (child of item.children; track $index) {
                    <li>
                      <ng-container *ngTemplateOutlet="inline; context: { $implicit: child }" />
                    </li>
                  }
                </ul>
              }
            </li>
          }
        </ul>
      } @else {
        <p class="md-paragraph">
          <ng-container *ngTemplateOutlet="inline; context: { $implicit: block.segments }" />
        </p>
      }
    }
  `,
  styles: `
    :host {
      display: block;
      line-height: 1.55;
      overflow-wrap: anywhere;
    }

    .md-heading {
      margin: var(--app-space-4) 0 var(--app-space-2);
      font-weight: var(--app-weight-semibold);
      line-height: 1.3;
    }

    .md-heading--2 {
      font-size: var(--app-text-lg);
    }

    .md-heading--3 {
      font-size: var(--app-text-md);
    }

    /* Les retours à la ligne voulus par l'IA à l'intérieur d'un paragraphe sont conservés. */
    .md-paragraph {
      margin: 0 0 var(--app-space-3);
      white-space: pre-line;
    }

    .md-list {
      margin: 0 0 var(--app-space-3);
      padding-left: var(--app-space-5);
    }

    .md-list--nested {
      margin: var(--app-space-1) 0 0;
    }

    .md-list li + li {
      margin-top: var(--app-space-1);
    }

    strong {
      font-weight: var(--app-weight-semibold);
    }

    /* Pas de marge autour du texte : c'est le conteneur (bulle, carte) qui gère l'espacement. */
    :first-child {
      margin-top: 0;
    }

    :last-child {
      margin-bottom: 0;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarkdownView {
  readonly content = input.required<string>();

  readonly blocks = computed(() => parseMarkdown(this.content()));
}
