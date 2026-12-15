/**
 * Modèles des notifications métier, calqués exactement sur les DTO de /api/notifications.
 * Ce sont des alertes enregistrées par le backend : alertes de stock et retards (communes à tous) et étapes
 * du circuit d'approbation (destinées à un seul rôle) ; rien à voir avec les messages éphémères de ToastService.
 * Le serveur ne renvoie que les notifications visibles par le rôle connecté : le front n'a rien à filtrer.
 * Le message est déjà rédigé en français par le serveur : le front l'affiche tel quel.
 */

/** Origine de l'alerte (mêmes valeurs que l'énumération du backend). */
export type NotificationType =
  | 'THRESHOLD_REACHED'
  | 'STOCKOUT_FORECAST'
  | 'LATE_DELIVERY'
  | 'APPROVAL_REQUESTED'
  | 'ORDER_APPROVED'
  | 'ORDER_REJECTED';

/**
 * Une notification. Nommée AppNotification et non Notification : ce nom est déjà pris par l'API
 * de notifications du navigateur (type global du DOM), ce qui prêterait à confusion.
 */
export interface AppNotification {
  id: number;
  type: NotificationType;
  message: string;
  /** Produit concerné (seuil atteint, rupture prévue) ; null pour une alerte sur un bon. */
  productId: number | null;
  /** Bon concerné (retard de livraison, approbation) ; null pour une alerte sur un produit. */
  purchaseOrderId: number | null;
  read: boolean;
  /** Date et heure au format ISO-8601. */
  createdAt: string;
}

/** Critères de GET /api/notifications. */
export interface NotificationFilter {
  unreadOnly: boolean;
  page: number;
  size: number;
}

/** Réponse de GET /api/notifications/unread-count et de POST /api/notifications/read-all. */
export interface NotificationCount {
  count: number;
}

/** Réponse de POST /api/notifications/check : nombre d'alertes créées par la vérification. */
export interface NotificationCheckResult {
  created: number;
}

/** Icône Material de chaque type, la même dans la cloche et sur la page « Notifications ». */
export const NOTIFICATION_TYPE_ICONS: Record<NotificationType, string> = {
  THRESHOLD_REACHED: 'inventory',
  STOCKOUT_FORECAST: 'trending_down',
  LATE_DELIVERY: 'schedule',
  // Icônes présentes dans la police embarquée (paquet material-icons) : la démo fonctionne hors ligne.
  APPROVAL_REQUESTED: 'pending_actions',
  ORDER_APPROVED: 'task_alt',
  ORDER_REJECTED: 'assignment_return',
};

/** Libellés français des types (texte alternatif de l'icône). */
export const NOTIFICATION_TYPE_LABELS: Record<NotificationType, string> = {
  THRESHOLD_REACHED: 'Seuil minimum atteint',
  STOCKOUT_FORECAST: 'Rupture prévue',
  LATE_DELIVERY: 'Livraison en retard',
  APPROVAL_REQUESTED: 'Bon à approuver',
  ORDER_APPROVED: 'Bon approuvé',
  ORDER_REJECTED: 'Bon refusé',
};

/**
 * Écran où traiter l'alerte : le détail du bon pour un retard ou une étape d'approbation, les prévisions pour un produit
 * (c'est là que se lisent son stock, sa date de rupture et l'action à mener). null si rien n'est lié.
 */
export function notificationLink(notification: AppNotification): string[] | null {
  if (notification.purchaseOrderId !== null) {
    return ['/orders', String(notification.purchaseOrderId)];
  }
  return notification.productId !== null ? ['/forecasts'] : null;
}

/** Texte du lien vers l'écran concerné, accordé avec notificationLink. */
export function notificationLinkLabel(notification: AppNotification): string {
  return notification.purchaseOrderId !== null ? 'Voir le bon' : 'Voir les prévisions';
}

/** Message affiché après « Vérifier maintenant ». */
export function checkResultMessage(result: NotificationCheckResult): string {
  if (result.created === 0) {
    return 'Vérification terminée : aucune nouvelle alerte.';
  }
  return `Vérification terminée : ${result.created} nouvelle(s) alerte(s).`;
}
