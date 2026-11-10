import { Routes } from '@angular/router';

import { authGuard } from './core/auth/auth.guard';
import { guestGuard } from './core/auth/guest.guard';
import { roleGuard } from './core/auth/role.guard';

/**
 * Routes de l'application. Chaque page est chargée à la demande (loadComponent)
 * pour garder un premier chargement léger.
 * Toutes les pages sauf /login sont des enfants du layout, protégé par authGuard :
 * une nouvelle page protégée n'a donc qu'à être ajoutée dans `children`.
 */
export const routes: Routes = [
  {
    path: 'login',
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
        loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.Dashboard),
      },
      {
        path: 'notifications',
        loadComponent: () =>
          import('./features/notifications/notifications').then((m) => m.Notifications),
      },
      {
        path: 'products',
        loadComponent: () => import('./features/products/products').then((m) => m.Products),
      },
      {
        path: 'stock',
        loadComponent: () => import('./features/stock/stock-movements').then((m) => m.StockMovements),
      },
      {
        path: 'forecasts',
        loadComponent: () => import('./features/forecasts/forecasts').then((m) => m.Forecasts),
      },
      {
        path: 'orders',
        loadComponent: () => import('./features/orders/orders').then((m) => m.Orders),
      },
      {
        path: 'orders/:id',
        loadComponent: () =>
          import('./features/orders/order-detail/order-detail').then((m) => m.OrderDetail),
      },
      {
        path: 'suppliers',
        loadComponent: () => import('./features/suppliers/suppliers').then((m) => m.Suppliers),
      },
      {
        path: 'users',
        loadComponent: () => import('./features/users/users').then((m) => m.Users),
        canActivate: [roleGuard],
        data: { roles: ['RESPONSABLE'] },
      },
    ],
  },
  { path: '**', redirectTo: '' },
];
