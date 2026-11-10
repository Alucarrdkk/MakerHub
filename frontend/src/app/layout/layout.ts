import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { AuthService } from '../core/auth/auth.service';
import { Role, ROLE_LABELS } from '../shared/models/user';
import { NotificationBell } from './notification-bell/notification-bell';

/**
 * Une entrée du menu latéral. `icon` est le nom d'une icône Material (ex. "home").
 * Sans `roles`, l'entrée est visible par tout utilisateur connecté.
 */
interface MenuEntry {
  label: string;
  icon: string;
  route: string;
  roles?: Role[];
}

/**
 * Menu de l'application : chaque nouvelle page ajoutée aux étapes suivantes
 * n'a besoin que d'une ligne ici (le filtrage par rôle est automatique).
 */
const MENU: MenuEntry[] = [
  { label: 'Tableau de bord', icon: 'dashboard', route: '/' },
  // Juste sous le tableau de bord : ce sont les deux écrans de suivi « qu'est-ce qui demande mon attention ? ».
  { label: 'Notifications', icon: 'notifications', route: '/notifications' },
  { label: 'Produits', icon: 'category', route: '/products' },
  { label: 'Mouvements de stock', icon: 'swap_vert', route: '/stock' },
  { label: 'Prévisions', icon: 'trending_down', route: '/forecasts' },
  { label: 'Bons de commande', icon: 'receipt_long', route: '/orders' },
  { label: 'Fournisseurs', icon: 'local_shipping', route: '/suppliers' },
  { label: 'Utilisateurs', icon: 'group', route: '/users', roles: ['RESPONSABLE'] },
];

/**
 * Coquille de l'application une fois connecté : menu latéral, barre du haut (cloche des notifications,
 * utilisateur, déconnexion) et page courante.
 */
@Component({
  selector: 'app-layout',
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    MatButtonModule,
    MatIconModule,
    MatListModule,
    MatSidenavModule,
    MatToolbarModule,
    NotificationBell,
  ],
  templateUrl: './layout.html',
  styleUrl: './layout.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Layout {
  private readonly authService = inject(AuthService);

  readonly user = this.authService.currentUser;
  readonly roleLabel = computed(() => {
    const user = this.user();
    return user ? ROLE_LABELS[user.role] : '';
  });

  /** Recalculé automatiquement si l'utilisateur connecté change. */
  readonly menu = computed(() => {
    const role = this.user()?.role;
    return MENU.filter((entry) => !entry.roles || (role && entry.roles.includes(role)));
  });

  logout(): void {
    this.authService.logout();
  }
}
