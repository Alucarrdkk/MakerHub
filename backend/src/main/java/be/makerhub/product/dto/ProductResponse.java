package be.makerhub.product.dto;

import java.math.BigDecimal;

/**
 * Produit tel qu'il est renvoyé par l'API. Le nom du fournisseur est inclus pour que la liste
 * s'affiche sans second appel ; belowThreshold indique un produit à réapprovisionner.
 * vatRate est le taux de TVA en pourcentage entier (0, 6, 12 ou 21) ; leadTimeDays, le délai de livraison
 * du produit en jours (celui qu'utilisent les calculs, pas le délai habituel du fournisseur).
 */
public record ProductResponse(
        Long id,
        String sku,
        String name,
        String unit,
        int currentStock,
        int minThreshold,
        int packSize,
        BigDecimal unitPrice,
        int vatRate,
        int leadTimeDays,
        Long supplierId,
        String supplierName,
        boolean belowThreshold) {
}
