import {
  AppNotification,
  checkResultMessage,
  NOTIFICATION_TYPE_ICONS,
  NOTIFICATION_TYPE_LABELS,
  notificationLink,
  notificationLinkLabel,
} from './notification';

/** Notification minimale pour les tests : seuls les éléments liés comptent ici. */
function notification(productId: number | null, purchaseOrderId: number | null): AppNotification {
  return { productId, purchaseOrderId } as AppNotification;
}

/** Lien d'une notification vers l'écran concerné, types du circuit d'approbation et message de la vérification manuelle. */
describe('Notifications', () => {
  it('mène au bon pour un retard, aux prévisions pour un produit', () => {
    expect(notificationLink(notification(null, 12))).toEqual(['/orders', '12']);
    expect(notificationLinkLabel(notification(null, 12))).toBe('Voir le bon');
    expect(notificationLink(notification(4, null))).toEqual(['/forecasts']);
    expect(notificationLinkLabel(notification(4, null))).toBe('Voir les prévisions');
    expect(notificationLink(notification(null, null))).toBeNull();
  });

  it('donne une icône et un libellé aux étapes du circuit d’approbation', () => {
    expect(NOTIFICATION_TYPE_ICONS.APPROVAL_REQUESTED).toBe('pending_actions');
    expect(NOTIFICATION_TYPE_ICONS.ORDER_APPROVED).toBe('task_alt');
    expect(NOTIFICATION_TYPE_ICONS.ORDER_REJECTED).toBe('assignment_return');
    expect(NOTIFICATION_TYPE_LABELS.APPROVAL_REQUESTED).toBe('Bon à approuver');
    expect(NOTIFICATION_TYPE_LABELS.ORDER_APPROVED).toBe('Bon approuvé');
    expect(NOTIFICATION_TYPE_LABELS.ORDER_REJECTED).toBe('Bon refusé');
  });

  it('mène au bon concerné pour une demande, une approbation ou un refus', () => {
    for (const type of ['APPROVAL_REQUESTED', 'ORDER_APPROVED', 'ORDER_REJECTED'] as const) {
      const approvalStep = { type, productId: null, purchaseOrderId: 412 } as AppNotification;
      expect(notificationLink(approvalStep)).toEqual(['/orders', '412']);
      expect(notificationLinkLabel(approvalStep)).toBe('Voir le bon');
    }
  });

  it('annonce le nombre d’alertes créées par la vérification', () => {
    expect(checkResultMessage({ created: 0 })).toBe(
      'Vérification terminée : aucune nouvelle alerte.',
    );
    expect(checkResultMessage({ created: 3 })).toBe(
      'Vérification terminée : 3 nouvelle(s) alerte(s).',
    );
  });
});
