package be.makerhub.order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderLineResponse;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.Product;
import be.makerhub.user.User;

/**
 * Conversion entité → DTO, écrite à la main pour rester simple à lire.
 * Le résumé lit le fournisseur (et les lignes, sauf si leurs totaux sont fournis) ; le détail lit aussi
 * les auteurs (création, soumission, validation, refus) et les produits des lignes :
 * ils doivent être chargés avec le bon (@EntityGraph) ou lus dans une transaction.
 * « Aujourd'hui » est fourni par l'appelant (horloge de l'application) pour calculer le retard, et le fuseau
 * de l'atelier pour retrouver le délai d'un bon validé (PurchaseOrder.leadTimeDays).
 */
public final class PurchaseOrderMapper {

    private PurchaseOrderMapper() {
    }

    /** Résumé d'un bon chargé AVEC ses lignes : nombre de lignes et montant sont calculés en Java. */
    public static PurchaseOrderSummary toSummary(PurchaseOrder order, LocalDate today) {
        return toSummary(order, today, new OrderLineTotals(order.getId(), order.getLines().size(), order.getTotalAmount()));
    }

    /**
     * Résumé d'un bon chargé SANS ses lignes (liste paginée) : nombre de lignes et montant viennent de la
     * requête agrégée. Le montant est présenté avec 2 décimales, comme le montant calculé par l'entité.
     */
    public static PurchaseOrderSummary toSummary(PurchaseOrder order, LocalDate today, OrderLineTotals totals) {
        return new PurchaseOrderSummary(
                order.getId(),
                order.getReference(),
                order.getSupplier().getId(),
                order.getSupplier().getName(),
                order.getStatus(),
                order.getCreatedAt(),
                order.getValidatedAt(),
                order.getExpectedDeliveryDate(),
                order.isLate(today),
                Math.toIntExact(totals.lineCount()),
                totals.totalAmount().setScale(2, RoundingMode.HALF_UP),
                order.getSubmittedAt());
    }

    /**
     * Détail complet. Le seuil d'approbation est fourni par l'appelant (PurchaseOrderService, qui le lit dans les
     * paramètres de gestion) : l'écran affiche le seuil et sait si le bon doit être approuvé sans connaître la règle.
     */
    public static PurchaseOrderDetail toDetail(PurchaseOrder order, LocalDate today, ZoneId zone,
                                               BigDecimal approvalThreshold) {
        List<PurchaseOrderLineResponse> lines = order.getLines().stream()
                .sorted(PurchaseOrderLine.BY_PRODUCT_NAME)
                .map(PurchaseOrderMapper::toLineResponse)
                .toList();
        return new PurchaseOrderDetail(
                order.getId(),
                order.getReference(),
                order.getSupplier().getId(),
                order.getSupplier().getName(),
                order.getStatus(),
                order.getCreatedAt(),
                order.getValidatedAt(),
                order.getExpectedDeliveryDate(),
                order.isLate(today),
                lines.size(),
                order.getTotalAmount(),
                order.getSubmittedAt(),
                fullNameOf(order.getCreatedBy()),
                order.getSupplier().getEmail(),
                order.leadTimeDays(zone),
                fullNameOf(order.getSubmittedBy()),
                fullNameOf(order.getValidatedBy()),
                order.getRejectedAt(),
                fullNameOf(order.getRejectedBy()),
                order.getRejectionReason(),
                order.requiresApproval(approvalThreshold),
                approvalThreshold,
                lines);
    }

    /** Nom affiché d'un auteur ; null si l'action n'a pas eu lieu ou si le compte a été supprimé. */
    private static String fullNameOf(User user) {
        return user == null ? null : user.getFullName();
    }

    private static PurchaseOrderLineResponse toLineResponse(PurchaseOrderLine line) {
        Product product = line.getProduct();
        return new PurchaseOrderLineResponse(
                line.getId(),
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getUnit(),
                product.getPackSize(),
                line.getQuantityOrdered(),
                line.getQuantityReceived(),
                line.getRemainingQuantity(),
                line.getUnitPrice(),
                line.getVatRate().percent(),
                line.getLineTotal(),
                line.getJustification());
    }
}
