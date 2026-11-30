package be.makerhub.ai.tool;

import java.math.BigDecimal;
import java.util.List;

/**
 * Résultat de l'outil getOrderDetail. Dates au format AAAA-MM-JJ (heure de l'atelier) ; lignes bornées,
 * lineCount = nombre total de lignes du bon.
 */
public record OrderDetail(
        String reference,
        String status,
        String supplierName,
        String createdAt,
        String validatedAt,
        String expectedDeliveryDate,
        boolean late,
        BigDecimal totalAmount,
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
