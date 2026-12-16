package be.makerhub.ai.tool;

import java.util.List;

/**
 * Résultat de l'outil getProductsToOrder : produits à réapprovisionner, du plus urgent au moins urgent
 * (liste bornée, totalCount = nombre total). Nombres arrondis pour l'affichage, dates au format AAAA-MM-JJ.
 *
 * Les totaux par statut portent sur TOUS les produits trouvés, même au-delà de la liste : un modèle compte mal les
 * éléments d'une liste, il recopie donc ces totaux. Leur somme vaut totalCount.
 */
public record ProductsToOrderResult(
        int totalCount,
        long outOfStockCount,
        long criticalCount,
        long toOrderCount,
        List<ProductToOrder> products) {

    /**
     * @param daysUntilStockout     null si aucune consommation
     * @param estimatedStockoutDate null si aucune consommation
     * @param proposedQuantity      quantité que Prévistock proposerait maintenant ; 0 si le besoin est couvert
     * @param alreadyInDraftOrPendingApproval déjà présent dans un brouillon ou un bon à approuver (la préparation d'un bon l'ignorerait)
     */
    public record ProductToOrder(
            Long productId,
            String sku,
            String name,
            String unit,
            String status,
            int currentStock,
            int minThreshold,
            double averageDailyConsumption,
            Double daysUntilStockout,
            String estimatedStockoutDate,
            Long supplierId,
            String supplierName,
            int leadTimeDays,
            long quantityOnOrder,
            int proposedQuantity,
            boolean alreadyInDraftOrPendingApproval,
            boolean unusualConsumption) {
    }
}
