import { CounterCard, counterCardsFor, counterClass } from './dashboard';

/** Cartes du tableau de bord selon le rôle, et mise en évidence des compteurs. */
describe('Tableau de bord', () => {
  const magasinierCards = counterCardsFor('MAGASINIER');
  const responsableCards = counterCardsFor('RESPONSABLE');

  function card(cards: CounterCard[], key: CounterCard['key']): CounterCard {
    return cards.find((c) => c.key === key) as CounterCard;
  }

  it('colore un compteur seulement quand il compte quelque chose', () => {
    expect(counterClass(card(magasinierCards, 'lateDeliveries'), 2)).toBe('counter--error-strong');
    expect(counterClass(card(magasinierCards, 'toOrder'), 1)).toBe('counter--warning');
    expect(counterClass(card(magasinierCards, 'lateDeliveries'), 0)).toBe('');
  });

  it('mène chaque compteur à l’écran où le traiter', () => {
    const routes = Object.fromEntries(magasinierCards.map((c) => [c.key, c.route]));
    expect(routes).toEqual({
      outOfStock: '/forecasts',
      critical: '/forecasts',
      toOrder: '/forecasts',
      draftOrders: '/orders',
      pendingApprovalOrders: '/orders',
      ordersAwaitingDelivery: '/orders',
      lateDeliveries: '/orders',
    });
  });

  it('responsable : « Bons à approuver » en tête des cartes achats, mise en évidence', () => {
    expect(responsableCards.map((c) => c.key)).toEqual([
      'outOfStock',
      'critical',
      'toOrder',
      'pendingApprovalOrders',
      'draftOrders',
      'ordersAwaitingDelivery',
      'lateDeliveries',
    ]);
    const approval = card(responsableCards, 'pendingApprovalOrders');
    expect(approval.label).toBe('Bons à approuver');
    expect(approval.tone).toBe('warning');
    expect(approval.icon).toBe('pending_actions');
  });

  it('magasinier : « En attente d’approbation » après ses brouillons, en simple suivi', () => {
    expect(magasinierCards.map((c) => c.key)).toEqual([
      'outOfStock',
      'critical',
      'toOrder',
      'draftOrders',
      'pendingApprovalOrders',
      'ordersAwaitingDelivery',
      'lateDeliveries',
    ]);
    const approval = card(magasinierCards, 'pendingApprovalOrders');
    expect(approval.label).toBe("En attente d'approbation");
    expect(approval.tone).toBe('primary');
  });

  it('ouvre la liste des bons filtrée sur les bons à approuver, pour les deux rôles', () => {
    for (const cards of [magasinierCards, responsableCards]) {
      const approval = card(cards, 'pendingApprovalOrders');
      expect(approval.route).toBe('/orders');
      expect(approval.queryParams).toEqual({ status: 'PENDING_APPROVAL' });
    }
  });

  it('sans rôle connu, ne met rien en avant (présentation du magasinier)', () => {
    expect(counterCardsFor(undefined)).toEqual(magasinierCards);
  });
});
