package be.makerhub.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import be.makerhub.order.PurchaseOrderStatus;

/**
 * Bon de commande tel qu'il apparaît dans la liste. Les instants (createdAt, validatedAt) sont au format
 * ISO-8601 en UTC ; validatedAt et expectedDeliveryDate valent null tant que le bon est un brouillon.
 * late est vrai pour un bon en attente de livraison dont la date prévue est dépassée.
 * totalAmount : somme des lignes en euros, 2 décimales.
 */
public record PurchaseOrderSummary(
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
        BigDecimal totalAmount) {
}
