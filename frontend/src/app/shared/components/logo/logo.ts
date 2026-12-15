import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Logo de Prévistock : un pictogramme (une caisse vue en perspective, sur fond orange « atelier »)
 * suivi du nom. Dessiné en SVG pour rester net à toutes les tailles ; le même dessin sert de favicon
 * (public/favicon.svg). Le nom prend la couleur du texte du parent (clair sur la barre latérale sombre).
 */
@Component({
  selector: 'app-logo',
  template: `
    <svg
      class="mark"
      viewBox="0 0 32 32"
      [attr.width]="size()"
      [attr.height]="size()"
      aria-hidden="true"
    >
      <rect class="mark-bg" width="32" height="32" rx="8" />
      <path class="mark-top" d="M16 6.5 25 11.5 16 16.5 7 11.5Z" />
      <path class="mark-left" d="M7 11.5 16 16.5V26L7 21Z" />
      <path class="mark-right" d="M25 11.5V21L16 26V16.5Z" />
    </svg>
    @if (showName()) {
      <span class="name">Prévistock</span>
    }
  `,
  styles: `
    :host {
      display: inline-flex;
      align-items: center;
      gap: var(--app-space-3);
    }

    .mark {
      flex: none;
    }

    .mark-bg {
      fill: var(--app-accent);
    }

    /* Trois faces de la caisse : du blanc plein au blanc translucide, pour donner le volume. */
    .mark-top,
    .mark-left,
    .mark-right {
      fill: var(--app-surface);
    }

    .mark-left {
      opacity: 0.78;
    }

    .mark-right {
      opacity: 0.5;
    }

    .name {
      font-size: 1.125rem;
      font-weight: var(--app-weight-semibold);
      letter-spacing: -0.01em;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Logo {
  /** Taille du pictogramme, en pixels. */
  readonly size = input(32);
  readonly showName = input(true);
}
