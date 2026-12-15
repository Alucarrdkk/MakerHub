/** Coût de l'IA sur une période, calqué sur le DTO AiUsageTotals. Montants estimés, en dollars. */
export interface AiUsageTotals {
  /** Nombre d'appels, échecs compris. */
  callCount: number;
  /** Appels dont le coût est inconnu : ils ne sont pas compris dans les montants. */
  unknownCostCallCount: number;
  estimatedCostUsd: number;
  assistantCostUsd: number;
  weeklyReportCostUsd: number;
}

/** Réponse de GET /api/ai-usage/summary (responsable uniquement). */
export interface AiUsageSummary {
  currentMonth: AiUsageTotals;
  previousMonth: AiUsageTotals;
  /** Depuis le premier appel enregistré. */
  allTime: AiUsageTotals;
}

/** Deux décimales comme un montant habituel, jusqu'à quatre car une question coûte environ 0,002 $. */
const COST_FORMAT = new Intl.NumberFormat('fr-BE', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 4,
});

/** « 0,00 $ », « 0,0019 $ », « 12,50 $ ». */
export function costLabel(costUsd: number): string {
  return `${COST_FORMAT.format(costUsd)} $`;
}

/** « 1 appel », « 12 appels », « 5 appels, dont 2 au coût inconnu ». */
export function callCountLabel(count: number, unknownCostCount: number): string {
  const calls = `${count} ${count >= 2 ? 'appels' : 'appel'}`;
  return unknownCostCount > 0 ? `${calls}, dont ${unknownCostCount} au coût inconnu` : calls;
}
