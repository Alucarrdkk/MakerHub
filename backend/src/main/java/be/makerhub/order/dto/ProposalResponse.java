package be.makerhub.order.dto;

import java.util.List;

/**
 * Résultat de la génération des propositions : les bons créés ou complétés, et le nombre de lignes ajoutées.
 * Liste vide et 0 quand il n'y a rien à proposer.
 */
public record ProposalResponse(List<PurchaseOrderSummary> orders, int createdLineCount) {
}
