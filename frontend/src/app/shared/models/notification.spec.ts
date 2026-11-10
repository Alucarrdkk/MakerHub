import {
  AppNotification,
  checkResultMessage,
  notificationLink,
  notificationLinkLabel,
} from './notification';

/** Notification minimale pour les tests : seuls les éléments liés comptent ici. */
function notification(productId: number | null, purchaseOrderId: number | null): AppNotification {
  return { productId, purchaseOrderId } as AppNotification;
}

/** Lien d'une notification vers l'écran concerné et message de la vérification manuelle. */
describe('Notifications', () => {
  it('mène au bon pour un retard, aux prévisions pour un produit', () => {
    expect(notificationLink(notification(null, 12))).toEqual(['/orders', '12']);
    expect(notificationLinkLabel(notification(null, 12))).toBe('Voir le bon');
    expect(notificationLink(notification(4, null))).toEqual(['/forecasts']);
    expect(notificationLinkLabel(notification(4, null))).toBe('Voir les prévisions');
    expect(notificationLink(notification(null, null))).toBeNull();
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
