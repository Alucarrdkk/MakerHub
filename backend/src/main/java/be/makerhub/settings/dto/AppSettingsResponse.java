package be.makerhub.settings.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Paramètres de gestion tels qu'ils sont renvoyés par l'API.
 *
 * @param approvalThreshold       seuil d'approbation des bons, en euros, avec 2 décimales
 * @param updatedAt               dernière modification ; null si les valeurs d'origine n'ont jamais été changées
 * @param updatedByName           nom complet de l'auteur de la dernière modification ; null si jamais modifié
 *                                ou si son compte a été supprimé
 */
public record AppSettingsResponse(
        BigDecimal approvalThreshold,
        int orderMarginDays,
        int coverageDays,
        BigDecimal unusualConsumptionRatio,
        Instant updatedAt,
        String updatedByName) {
}
