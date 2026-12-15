package be.makerhub.ai.usage;

import java.math.BigDecimal;

import be.makerhub.ai.AiFeature;

/**
 * Appels d'une fonctionnalité sur une période, additionnés par la base.
 *
 * @param callCount          nombre d'appels, échecs compris
 * @param knownCostCallCount nombre d'appels dont le coût est connu
 * @param estimatedCostUsd   somme des coûts connus ; null si aucun ne l'est
 */
public record FeatureUsage(AiFeature feature, long callCount, long knownCostCallCount, BigDecimal estimatedCostUsd) {
}
