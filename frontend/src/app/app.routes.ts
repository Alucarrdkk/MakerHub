import { Routes } from '@angular/router';

import { authGuard } from './core/auth/auth.guard';
import { guestGuard } from './core/auth/guest.guard';
import { roleGuard } from './core/auth/role.guard';

/**
 * Routes de l'application. Chaque page est chargée à la demande (loadComponent)
 * pour garder un premier chargement léger.
 * Toutes les pages sauf /login sont des enfants du layout, protégé par authGuard :
 * une nouvelle page protégée n'a donc qu'à être ajoutée dans `children`.
 * `title` donne le titre de l'onglet du navigateur (« Produits — Prévistock », voir PageTitleStrategy).
 */
export const routes: Routes = [
  {
    path: 'login',
    title: 'Connexion',
    loadComponent: () => import('./features/login/login').then((m) => m.Login),
    canActivate: [guestGuard],
  },
  {
    path: '',
    loadComponent: () => import('./layout/layout').then((m) => m.Layout),
    canActivate: [authGuard],
    children: [
      {
        path: '',
        title: 'Tableau de bord',
        loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.Dashboard),
      },
      {
        path: 'notifications',
        title: 'Notifications',
        loadComponent: () =>
          import('./features/notifications/notifications').then((m) => m.Notifications),
      },
      {
        path: 'assistant',
        title: 'Assistant IA',
        loadComponent: () => import('./features/assistant/assistant').then((m) => m.Assistant),
      },
      {
        path: 'reports',
        title: 'Rapports hebdomadaires',
        loadComponent: () =>
          import('./features/reports/weekly-reports').then((m) => m.WeeklyReports),
      },
      {
        path: 'reports/:id',
        title: 'Rapport hebdomadaire',
        loadComponent: () =>
          import('./features/reports/weekly-report-detail/weekly-report-detail').then(
            (m) => m.WeeklyReportDetailPage,
          ),
      },
      {
        path: 'products',
        title: 'Produits',
        loadComponent: () => import('./features/products/products').then((m) => m.Products),
      },
      {
        path: 'stock',
        title: 'Mouvements de stock',
        loadComponent: () =>
          import('./features/stock/stock-movements').then((m) => m.StockMovements),
      },
      {
        path: 'forecasts',
        title: 'Prévisions',
        loadComponent: () => import('./features/forecasts/forecasts').then((m) => m.Forecasts),
      },
      {
        path: 'orders',
        title: 'Bons de commande',
        loadComponent: () => import('./features/orders/orders').then((m) => m.Orders),
      },
      {
        path: 'orders/:id',
        title: 'Bon de commande',
        loadComponent: () =>
          import('./features/orders/order-detail/order-detail').then((m) => m.OrderDetail),
      },
      {
        path: 'suppliers',
        title: 'Fournisseurs',
        loadComponent: () => import('./features/suppliers/suppliers').then((m) => m.Suppliers),
      },
      {
        path: 'users',
        title: 'Utilisateurs',
        loadComponent: () => import('./features/users/users').then((m) => m.Users),
        canActivate: [roleGuard],
        data: { roles: ['RESPONSABLE'] },
      },
      {
        path: 'settings',
        title: 'Paramètres',
        loadComponent: () => import('./features/settings/settings').then((m) => m.SettingsPage),
        canActivate: [roleGuard],
        data: { roles: ['RESPONSABLE'] },
      },
    ],
  },
  { path: '**', redirectTo: '' },
];
