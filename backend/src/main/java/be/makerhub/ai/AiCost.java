package be.makerhub.ai;

import java.math.BigDecimal;

/**
 * Jetons consommés par une question et coût ESTIMÉ (la facture du fournisseur fait foi).
 *
 * Les jetons couvrent tous les allers-retours avec le modèle pendant la question (appels d'outils compris).
 *
 * @param inputTokens   jetons envoyés au modèle ; null si le fournisseur ne les a pas indiqués
 * @param outputTokens  jetons produits par le modèle, réflexion comprise ; null si inconnus
 * @param estimatedUsd  coût estimé en dollars ; null si les jetons sont inconnus ou si le modèle n'a pas de prix
 */
public record AiCost(Integer inputTokens, Integer outputTokens, BigDecimal estimatedUsd) {

    /** Rien de connu : ni jetons ni coût. */
    public static final AiCost UNKNOWN = new AiCost(null, null, null);
}
