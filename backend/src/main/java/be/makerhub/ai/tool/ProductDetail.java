package be.makerhub.ai.tool;

import java.math.BigDecimal;

/**
 * Résultat de l'outil getProductDetail. Consommations au centième, jours au dixième vers le bas
 * (mêmes arrondis que la page Prévisions), dates au format AAAA-MM-JJ.
 *
 * @param vatRate               taux de TVA du produit en pourcentage entier (les prix restent HTVA)
 * @param leadTimeDays          délai de livraison DU PRODUIT, seul délai utilisé par les calculs (étape 17)
 * @param recentVsAverageRatio  consommation récente ÷ consommation moyenne ; null si la moyenne est nulle
 * @param proposedQuantity      null si le produit n'est pas à commander
 * @param proposalJustification explication chiffrée de la quantité proposée ; null si le produit n'est pas à commander
 */
public record ProductDetail(
        Long id,
        String sku,
        String name,
        String unit,
        int currentStock,
        int minThreshold,
        int packSize,
        BigDecimal unitPrice,
        int vatRate,
        String supplierName,
        int leadTimeDays,
        String status,
        double averageDailyConsumption,
        double recentDailyConsumption,
        Double recentVsAverageRatio,
        boolean unusualConsumption,
        Double daysUntilStockout,
        String estimatedStockoutDate,
        long quantityOnOrder,
        Integer proposedQuantity,
        String proposalJustification) {
}
