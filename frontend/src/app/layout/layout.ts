import { BreakpointObserver } from '@angular/cdk/layout';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatDividerModule } from '@angular/material/divider';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { MatSidenavModule } from '@angular/material/sidenav';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';

import { AuthService } from '../core/auth/auth.service';
import { ROLE_LABELS } from '../shared/models/user';
import { findMenuEntry, initialsOf, menuSectionsFor } from './menu';
import { NotificationBell } from './notification-bell/notification-bell';
import { SidebarBrand } from './sidebar-brand/sidebar-brand';

/**
 * Sous cette largeur (tablette), le menu latéral devient un tiroir ouvert par le bouton « Menu ».
 * Même valeur que $compact-layout dans src/styles/_breakpoints.scss : les deux doivent rester accordées.
 */
const COMPACT_LAYOUT_QUERY = '(max-width: 1099.98px)';

/**
 * Coquille de l'application une fois connecté : menu latéral sombre (logo et nom de l'entreprise, puis
 * sections), barre du haut (titre de la page, cloche des notifications, menu du compte) et page courante.
 * Sur un écran étroit, le menu se replie en tiroir pour laisser toute la largeur au contenu.
 */
@Component({
  selector: 'app-layout',
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    MatButtonModule,
    MatDividerModule,
    MatIconModule,
    MatMenuModule,
    MatSidenavModule,
    NotificationBell,
    SidebarBrand,
  ],
  templateUrl: './layout.html',
  styleUrl: './layout.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Layout {
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);

  readonly user = this.authService.currentUser;
  readonly roleLabel = computed(() => {
    const user = this.user();
    return user ? ROLE_LABELS[user.role] : '';
  });
  readonly initials = computed(() => initialsOf(this.user()?.fullName ?? ''));

  /** Recalculé automatiquement si l'utilisateur connecté change. */
  readonly menuSections = computed(() => menuSectionsFor(this.user()?.role));

  /** Vrai sur un écran étroit : le menu est alors un tiroir, fermé par défaut. */
  readonly compact = toSignal(
    inject(BreakpointObserver)
      .observe(COMPACT_LAYOUT_QUERY)
      .pipe(map((state) => state.matches)),
    { initialValue: false },
  );
  readonly drawerOpen = signal(false);

  /** Adresse courante, suivie pour afficher le titre de la page dans la barre du haut. */
  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      map((event) => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  readonly currentEntry = computed(() => findMenuEntry(this.url()));

  constructor() {
    // Le tiroir repart fermé à chaque changement de disposition. Sinon, l'ouverture automatique du menu
    // fixe sur grand écran (qui émet openedChange(true)) le laisserait ouvert par-dessus le contenu
    // quand la fenêtre passe sous 1100 px.
    effect(() => {
      this.compact();
      untracked(() => this.drawerOpen.set(false));
    });
  }

  /** En mode tiroir, choisir une page referme le menu ; sans effet quand le menu est fixe. */
  closeDrawer(): void {
    this.drawerOpen.set(false);
  }

  logout(): void {
    this.authService.logout();
  }
}
