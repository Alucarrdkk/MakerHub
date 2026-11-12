import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * En-tête commun à toutes les pages : titre, sous-titre facultatif et actions à droite.
 * Les actions (boutons) sont passées en contenu ; des pastilles à côté du titre (statut d'un bon…)
 * se placent avec l'attribut `pageHeaderBadges`.
 *
 * Utilisation :
 *   <app-page-header heading="Produits" subtitle="…">
 *     <button mat-flat-button>Nouveau produit</button>
 *   </app-page-header>
 *
 * L'entrée s'appelle `heading` et non `title` : `title` est un attribut HTML natif, qui afficherait
 * une infobulle sur tout l'en-tête.
 */
@Component({
  selector: 'app-page-header',
  template: `
    <div class="text">
      <div class="title-row">
        <h1 class="page-title">{{ heading() }}</h1>
        <ng-content select="[pageHeaderBadges]" />
      </div>
      @if (subtitle()) {
        <p class="page-subtitle">{{ subtitle() }}</p>
      }
    </div>
    <div class="actions">
      <ng-content />
    </div>
  `,
  styles: `
    :host {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--app-space-3) var(--app-space-4);
      margin-bottom: var(--app-space-6);
    }

    .text {
      min-width: 0;
    }

    .title-row {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--app-space-2) var(--app-space-3);
    }

    /* Vide quand la page n'a pas d'action : n'occupe alors aucune place. */
    .actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--app-space-2);
    }

    .actions:empty {
      display: none;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PageHeader {
  readonly heading = input.required<string>();
  readonly subtitle = input<string | null>(null);
}
