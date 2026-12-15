package be.makerhub.order.dto;

import java.math.BigDecimal;

/**
 * Ligne d'un bon de commande. Les informations du produit sont incluses pour que le bon s'affiche
 * sans autre appel. unitPrice est le prix figé à l'ajout de la ligne ; lineTotal = unitPrice × quantityOrdered (HTVA).
 * vatRate est le taux de TVA figé à l'ajout de la ligne, en pourcentage entier (0, 6, 12 ou 21).
 * justification explique une ligne proposée automatiquement ; null pour une ligne saisie à la main.
 * remainingQuantity = quantityOrdered − quantityReceived : calculé ici pour que le frontend (formulaire de
 * réception) n'ait pas à refaire la règle.
 */
public record PurchaseOrderLineResponse(
        Long id,
        Long productId,
        String sku,
        String name,
        String unit,
        int packSize,
        int quantityOrdered,
        int quantityReceived,
        int remainingQuantity,
        BigDecimal unitPrice,
        int vatRate,
        BigDecimal lineTotal,
        String justification) {
}
