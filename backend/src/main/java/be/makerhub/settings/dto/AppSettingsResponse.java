package be.makerhub.settings.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Paramètres de gestion tels qu'ils sont renvoyés par l'API.
 *
 * @param approvalThreshold       seuil d'approbation des bons, en euros, avec 2 décimales
 * @param aiProvider              fournisseur d'IA EFFECTIF (« anthropic » ou « google-genai »), qui rédige les réponses
 *                                de l'assistant et les rapports : celui choisi par le responsable s'il a une clé API,
 *                                sinon celui par défaut de la configuration (AI_PROVIDER, ou le premier configuré).
 *                                Seul cas hors de ces deux valeurs : aucune clé et AI_PROVIDER inconnu, la valeur brute
 *                                de AI_PROVIDER est alors renvoyée (comme GET /api/assistant/status)
 * @param unavailableAiChoice     fournisseur choisi par le responsable mais dont la clé API a été retirée du serveur
 *                                (aiProvider le remplace en attendant) ; null si le choix est utilisable ou absent
 * @param updatedAt               dernière modification ; null si les valeurs d'origine n'ont jamais été changées
 * @param updatedByName           nom complet de l'auteur de la dernière modification ; null si jamais modifié
 *                                ou si son compte a été supprimé
 */
public record AppSettingsResponse(
        BigDecimal approvalThreshold,
        int orderMarginDays,
        int coverageDays,
        BigDecimal unusualConsumptionRatio,
        String aiProvider,
        String unavailableAiChoice,
        Instant updatedAt,
        String updatedByName) {
}
