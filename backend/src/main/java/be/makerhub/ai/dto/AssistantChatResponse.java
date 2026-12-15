package be.makerhub.ai.dto;

import java.math.BigDecimal;
import java.util.List;

import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Réponse de l'assistant.
 *
 * @param reply       texte de la réponse, en Markdown restreint (titres, listes, gras)
 * @param draftOrders brouillons préparés PENDANT cette question (vide sinon) : le lien vers un brouillon vient
 *                    du serveur, jamais du texte du modèle
 * @param sources     libellés des données consultées (un par outil appelé, sans doublon, dans l'ordre)
 * @param truncated   réponse coupée par la limite de longueur du modèle
 * @param provider    fournisseur qui a répondu (« anthropic » ou « google-genai ») : le fournisseur effectif
 * @param model       modèle qui a répondu (ex. claude-opus-5-5)
 * @param inputTokens      jetons envoyés au modèle pendant la question (outils compris) ; null si inconnus
 * @param outputTokens     jetons produits par le modèle, réflexion comprise ; null si inconnus
 * @param estimatedCostUsd coût ESTIMÉ en dollars (la facture du fournisseur fait foi) ; null si inconnu
 */
public record AssistantChatResponse(
        String reply,
        List<PurchaseOrderSummary> draftOrders,
        List<String> sources,
        boolean truncated,
        String provider,
        String model,
        Integer inputTokens,
        Integer outputTokens,
        BigDecimal estimatedCostUsd) {
}
