package be.makerhub.ai.usage.dto;

/**
 * Coût de l'IA présenté au responsable.
 *
 * @param currentMonth  du premier jour du mois en cours jusqu'à maintenant
 * @param previousMonth mois précédent complet
 * @param allTime       depuis le premier appel enregistré
 */
public record AiUsageSummaryResponse(AiUsageTotals currentMonth, AiUsageTotals previousMonth, AiUsageTotals allTime) {
}
