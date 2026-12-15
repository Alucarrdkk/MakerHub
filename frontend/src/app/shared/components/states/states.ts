import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';

/*
 * Les trois états d'un contenu qui n'est pas (encore) affichable : chargement, vide, erreur.
 * Une seule présentation pour toute l'application, dans une cellule de tableau comme dans une page.
 * Ils partagent la même mise en page, définie une fois dans STATE_STYLES et appliquée à l'élément hôte (:host).
 */

/** Mise en page commune : bloc centré, icône au-dessus du message. `compact` réduit les marges (petits blocs). */
const STATE_STYLES = `
  :host {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: var(--app-space-2);
    padding: var(--app-space-8) var(--app-space-4);
    text-align: center;
    color: var(--app-text-secondary);
  }

  /* Dans une carte : mêmes marges qu'une ligne de liste, pour s'aligner sur le titre de la carte. */
  :host(.compact) {
    flex-direction: row;
    justify-content: flex-start;
    padding: var(--app-space-3) var(--app-space-4);
    text-align: left;
  }

  .message {
    margin: 0;
    max-width: 36rem;
  }

  .icon {
    width: var(--app-icon-lg);
    height: var(--app-icon-lg);
    font-size: var(--app-icon-lg);
    color: var(--app-border-strong);
  }

  :host(.compact) .icon {
    width: var(--app-icon-md);
    height: var(--app-icon-md);
    font-size: var(--app-icon-md);
  }
`;

/** Chargement en cours : petit indicateur rotatif et texte, annoncé aux lecteurs d'écran. */
@Component({
  selector: 'app-loading-state',
  imports: [MatProgressSpinnerModule],
  template: `
    <mat-progress-spinner mode="indeterminate" diameter="24" aria-hidden="true" />
    <p class="message">{{ label() }}</p>
  `,
  styles: STATE_STYLES,
  host: { role: 'status' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LoadingState {
  readonly label = input('Chargement…');
}

/**
 * Rien à afficher (liste vide, aucun résultat, tout va bien). `tone="success"` colore l'icône en vert
 * pour un message rassurant (« Aucune livraison en retard »). Un contenu projeté (bouton…) s'affiche dessous.
 */
@Component({
  selector: 'app-empty-state',
  imports: [MatIconModule],
  template: `
    <mat-icon class="icon" [class.icon--success]="tone() === 'success'" aria-hidden="true">{{
      icon()
    }}</mat-icon>
    <p class="message">{{ message() }}</p>
    <ng-content />
  `,
  styles: [
    STATE_STYLES,
    `
      .icon--success {
        color: var(--app-success);
      }
    `,
  ],
  host: { '[class.compact]': 'compact()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EmptyState {
  readonly message = input.required<string>();
  readonly icon = input('inbox');
  readonly tone = input<'neutral' | 'success'>('neutral');
  readonly compact = input(false);
}

/** Échec du chargement : message du serveur et bouton « Réessayer », qui émet `retry`. */
@Component({
  selector: 'app-error-state',
  imports: [MatButtonModule, MatIconModule],
  template: `
    <mat-icon class="icon icon--error" aria-hidden="true">error_outline</mat-icon>
    <p class="message">{{ message() }}</p>
    <button mat-stroked-button type="button" (click)="retry.emit()">
      <mat-icon>refresh</mat-icon>
      Réessayer
    </button>
  `,
  styles: [
    STATE_STYLES,
    `
      .icon--error {
        color: var(--app-error);
      }

      .message {
        color: var(--app-text);
      }
    `,
  ],
  host: { role: 'alert' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ErrorState {
  readonly message = input.required<string>();
  readonly retry = output<void>();
}
