package be.makerhub.order;

import java.math.BigDecimal;

/**
 * Nombre de lignes et montant total d'un bon, calculés par la base (requête agrégée
 * PurchaseOrderLineRepository.sumTotalsByOrder) : la liste paginée des bons les affiche sans charger les lignes.
 */
public record OrderLineTotals(Long orderId, long lineCount, BigDecimal totalAmount) {

    /** Bon sans ligne (brouillon vide) : absent du résultat de la requête agrégée. */
    static OrderLineTotals none(Long orderId) {
        return new OrderLineTotals(orderId, 0, BigDecimal.ZERO);
    }
}
