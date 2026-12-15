package be.makerhub.ai.usage.dto;

import java.math.BigDecimal;

/**
 * Coût de l'IA sur une période, en dollars (estimation : la facture du fournisseur fait foi).
 *
 * @param callCount            nombre d'appels, échecs compris
 * @param unknownCostCallCount appels dont le coût est inconnu, donc absents des montants
 * @param estimatedCostUsd     total ; 0 s'il n'y a eu aucun appel au coût connu
 * @param assistantCostUsd     part des questions à l'assistant
 * @param weeklyReportCostUsd  part des rapports hebdomadaires
 */
public record AiUsageTotals(
        long callCount,
        long unknownCostCallCount,
        BigDecimal estimatedCostUsd,
        BigDecimal assistantCostUsd,
        BigDecimal weeklyReportCostUsd) {
}
