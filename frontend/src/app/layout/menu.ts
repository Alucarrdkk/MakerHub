/**
 * Configuration du menu latéral et petites fonctions de la coquille (sans Angular, donc faciles à tester).
 */
import { Role } from '../shared/models/user';

/** Sections du menu, dans l'ordre d'affichage. */
export type MenuSection = 'Pilotage' | 'Stock' | 'Achats' | 'Administration';
const SECTIONS: MenuSection[] = ['Pilotage', 'Stock', 'Achats', 'Administration'];

/**
 * Une entrée du menu latéral. `icon` est le nom d'une icône Material (ex. "home").
 * Sans `roles`, l'entrée est visible par tout utilisateur connecté.
 */
export interface MenuEntry {
  label: string;
  icon: string;
  route: string;
  section: MenuSection;
  roles?: Role[];
}

/** Une section du menu et ses entrées visibles. */
export interface MenuGroup {
  section: MenuSection;
  entries: MenuEntry[];
}

/**
 * Menu de l'application : chaque nouvelle page n'a besoin que d'une ligne ici
 * (le regroupement par section et le filtrage par rôle sont automatiques).
 */
const MENU: MenuEntry[] = [
  // « Pilotage » : les écrans de suivi, « qu'est-ce qui demande mon attention ? ».
  { label: 'Tableau de bord', icon: 'space_dashboard', route: '/', section: 'Pilotage' },
  { label: 'Notifications', icon: 'notifications', route: '/notifications', section: 'Pilotage' },
  { label: 'Prévisions', icon: 'trending_down', route: '/forecasts', section: 'Pilotage' },
  { label: 'Assistant IA', icon: 'smart_toy', route: '/assistant', section: 'Pilotage' },
  { label: 'Rapports hebdomadaires', icon: 'summarize', route: '/reports', section: 'Pilotage' },
  { label: 'Produits', icon: 'category', route: '/products', section: 'Stock' },
  { label: 'Mouvements de stock', icon: 'swap_vert', route: '/stock', section: 'Stock' },
  { label: 'Bons de commande', icon: 'receipt_long', route: '/orders', section: 'Achats' },
  { label: 'Fournisseurs', icon: 'local_shipping', route: '/suppliers', section: 'Achats' },
  {
    label: 'Utilisateurs',
    icon: 'group',
    route: '/users',
    section: 'Administration',
    roles: ['RESPONSABLE'],
  },
  {
    label: 'Paramètres',
    icon: 'tune',
    route: '/settings',
    section: 'Administration',
    roles: ['RESPONSABLE'],
  },
];

/** Menu visible pour ce rôle, regroupé par section ; une section vide n'est pas renvoyée. */
export function menuSectionsFor(role: Role | undefined): MenuGroup[] {
  const visible = MENU.filter((entry) => !entry.roles || (role && entry.roles.includes(role)));
  return SECTIONS.map((section) => ({
    section,
    entries: visible.filter((entry) => entry.section === section),
  })).filter((group) => group.entries.length > 0);
}

/**
 * Entrée du menu de la page affichée : la plus longue route qui préfixe l'adresse
 * (/orders/12 appartient donc à « Bons de commande »). « / » ne correspond qu'à lui-même ;
 * les paramètres (?…) et l'ancre (#…) sont ignorés.
 */
export function findMenuEntry(url: string): MenuEntry | undefined {
  const path = url.split(/[?#]/)[0];
  return MENU.filter((entry) =>
    entry.route === '/' ? path === '/' : path === entry.route || path.startsWith(entry.route + '/'),
  ).sort((a, b) => b.route.length - a.route.length)[0];
}

/** Initiales affichées dans la pastille de l'utilisateur : « Marc Magasinier » donne « MM ». */
export function initialsOf(fullName: string): string {
  return fullName
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((word) => word[0].toUpperCase())
    .join('');
}
