package be.makerhub.product.dto;

import java.math.BigDecimal;

/**
 * Produit tel qu'il est renvoyé par l'API. Le nom du fournisseur est inclus pour que la liste
 * s'affiche sans second appel ; belowThreshold indique un produit à réapprovisionner.
 * vatRate est le taux de TVA en pourcentage entier (0, 6, 12 ou 21).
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
        Long supplierId,
        String supplierName,
        boolean belowThreshold) {
}
