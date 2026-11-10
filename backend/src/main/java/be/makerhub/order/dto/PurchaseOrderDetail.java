package be.makerhub.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import be.makerhub.order.PurchaseOrderStatus;

/**
 * Bon de commande complet : les champs de PurchaseOrderSummary, les informations utiles du fournisseur,
 * l'auteur (null si son compte a été supprimé) et les lignes triées par nom de produit.
 */
public record PurchaseOrderDetail(
        Long id,
        String reference,
        Long supplierId,
        String supplierName,
        PurchaseOrderStatus status,
        Instant createdAt,
        Instant validatedAt,
        LocalDate expectedDeliveryDate,
        boolean late,
        int lineCount,
        BigDecimal totalAmount,
        String createdByName,
        String supplierEmail,
        int supplierLeadTimeDays,
        List<PurchaseOrderLineResponse> lines) {
}
