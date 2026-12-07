package be.makerhub.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import be.makerhub.order.PurchaseOrderStatus;

/**
 * Bon de commande complet : les champs de PurchaseOrderSummary, les informations utiles du fournisseur,
 * l'auteur (null si son compte a été supprimé), le circuit d'approbation et les lignes triées par nom de produit.
 *
 * Circuit d'approbation : les noms valent null si l'action n'a pas eu lieu ou si le compte a été supprimé
 * (validatedByName est aussi null pour les bons validés avant l'étape 8b). Le dernier refus (rejected…) reste
 * renseigné après une approbation ultérieure, comme trace. approvalRequired = totalAmount > approvalThreshold,
 * calculé par le serveur ; approvalThreshold est le seuil actuel (paramètres de gestion), fourni pour l'affichage.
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
        Instant submittedAt,
        String createdByName,
        String supplierEmail,
        int supplierLeadTimeDays,
        String submittedByName,
        String validatedByName,
        Instant rejectedAt,
        String rejectedByName,
        String rejectionReason,
        boolean approvalRequired,
        BigDecimal approvalThreshold,
        List<PurchaseOrderLineResponse> lines) {
}
