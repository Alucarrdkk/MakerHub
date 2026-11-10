import { COUNTER_CARDS, CounterCard, counterClass } from './dashboard';

/** Mise en évidence des compteurs du tableau de bord. */
describe('Tableau de bord', () => {
  const lateDeliveries = COUNTER_CARDS.find((card) => card.key === 'lateDeliveries') as CounterCard;
  const toOrder = COUNTER_CARDS.find((card) => card.key === 'toOrder') as CounterCard;

  it('colore un compteur seulement quand il compte quelque chose', () => {
    expect(counterClass(lateDeliveries, 2)).toBe('counter--error-strong');
    expect(counterClass(toOrder, 1)).toBe('counter--warning');
    expect(counterClass(lateDeliveries, 0)).toBe('');
  });

  it('mène chaque compteur à l’écran où le traiter', () => {
    const routes = Object.fromEntries(COUNTER_CARDS.map((card) => [card.key, card.route]));
    expect(routes).toEqual({
      outOfStock: '/forecasts',
      critical: '/forecasts',
      toOrder: '/forecasts',
      draftOrders: '/orders',
      ordersAwaitingDelivery: '/orders',
      lateDeliveries: '/orders',
    });
  });
});
