package be.makerhub.ai.tool;

import java.math.BigDecimal;
import java.util.List;

/**
 * Résultat de l'outil getOpenOrders : bons attendus (retards en tête) et brouillons à valider.
 * Les listes sont bornées ; les compteurs donnent les totaux.
 */
public record OpenOrders(
        int awaitingCount,
        long lateCount,
        List<OpenOrder> awaiting,
        long draftCount,
        List<OpenOrder> drafts) {

    /**
     * @param expectedDeliveryDate AAAA-MM-JJ ; null pour un brouillon
     * @param daysLate             jours de retard ; 0 si le bon n'est pas en retard
     */
    public record OpenOrder(
            String reference,
            String supplierName,
            String status,
            String expectedDeliveryDate,
            boolean late,
            long daysLate,
            int lineCount,
            BigDecimal totalAmount) {
    }
}
