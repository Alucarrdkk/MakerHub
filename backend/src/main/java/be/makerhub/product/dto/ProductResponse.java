package be.makerhub.product.dto;

import java.math.BigDecimal;

/**
 * Produit tel qu'il est renvoyé par l'API. Le nom du fournisseur est inclus pour que la liste
 * s'affiche sans second appel ; belowThreshold indique un produit à réapprovisionner.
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
        Long supplierId,
        String supplierName,
        boolean belowThreshold) {
}
