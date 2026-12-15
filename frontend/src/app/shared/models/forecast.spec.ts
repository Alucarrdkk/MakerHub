import {
  countForecasts,
  filterForecasts,
  Forecast,
  ForecastStatus,
  stockoutDelayLabel,
} from './forecast';

/** Prévision minimale pour les tests : seuls le statut, le délai et la hausse comptent ici. */
function forecast(
  status: ForecastStatus,
  daysUntilStockout: number | null = 10,
  unusual = false,
): Forecast {
  return { status, daysUntilStockout, unusualConsumption: unusual } as Forecast;
}

/** Logique d'affichage de la page « Prévisions » : compteurs, filtre et délai avant rupture. */
describe('Prévisions de rupture', () => {
  const forecasts = [
    forecast('OUT_OF_STOCK', 0),
    forecast('CRITICAL', 2, true),
    forecast('TO_ORDER', 9),
    forecast('TO_ORDER', 12),
    forecast('OK', 60, true),
  ];

  it('compte chaque statut, et les hausses inhabituelles quel que soit le statut', () => {
    expect(countForecasts(forecasts)).toEqual({
      outOfStock: 1,
      critical: 1,
      toOrder: 2,
      unusual: 2,
    });
    expect(countForecasts([])).toEqual({ outOfStock: 0, critical: 0, toOrder: 0, unusual: 0 });
  });

  it('« À traiter » retire les produits OK sans changer l’ordre reçu', () => {
    const toProcess = filterForecasts(forecasts, 'TO_PROCESS');
    expect(toProcess.map((f) => f.status)).toEqual([
      'OUT_OF_STOCK',
      'CRITICAL',
      'TO_ORDER',
      'TO_ORDER',
    ]);
    expect(filterForecasts(forecasts, 'ALL')).toEqual(forecasts);
  });

  it('formule le délai avant rupture en arrondissant à l’entier inférieur', () => {
    expect(stockoutDelayLabel(forecast('OUT_OF_STOCK', 0))).toBe("Aujourd'hui");
    expect(stockoutDelayLabel(forecast('OK', null))).toBe('Pas de consommation');
    expect(stockoutDelayLabel(forecast('CRITICAL', 0.4))).toBe("dans moins d'un jour");
    expect(stockoutDelayLabel(forecast('CRITICAL', 1.8))).toBe('dans 1 jour');
    expect(stockoutDelayLabel(forecast('TO_ORDER', 4.9))).toBe('dans 4 jours');
  });
});
