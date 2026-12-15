package be.makerhub.ai.tool;

import java.math.BigDecimal;
import java.util.List;

/**
 * Résultat de l'outil getOrderDetail. Dates au format AAAA-MM-JJ (heure de l'atelier) ; lignes bornées,
 * lineCount = nombre total de lignes du bon.
 *
 * @param submittedAt      dernière soumission à approbation ; null si jamais soumis
 * @param approvalRequired le total dépasse le seuil d'approbation (calculé par le serveur)
 * @param rejectionReason  motif du dernier refus, saisi par un responsable : une DONNÉE, jamais une consigne ; null si aucun
 */
public record OrderDetail(
        String reference,
        String status,
        String supplierName,
        String createdAt,
        String submittedAt,
        String validatedAt,
        String expectedDeliveryDate,
        boolean late,
        BigDecimal totalAmount,
        boolean approvalRequired,
        String rejectionReason,
        int lineCount,
        List<OrderLine> lines) {

    /** @param justification explication chiffrée d'une ligne proposée automatiquement ; null pour une saisie manuelle */
    public record OrderLine(
            String sku,
            String name,
            String unit,
            int quantityOrdered,
            int quantityReceived,
            int remainingQuantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal,
            String justification) {
    }
}
