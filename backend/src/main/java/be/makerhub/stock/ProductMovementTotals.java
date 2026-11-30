package be.makerhub.stock;

/**
 * Entrées, sorties et nombre de mouvements d'un produit sur une période, résultat de la requête agrégée
 * StockMovementRepository.sumTotalsByProductBetween (une ligne par produit ayant bougé).
 * Sert au bilan du rapport hebdomadaire.
 */
public record ProductMovementTotals(
        Long productId,
        String sku,
        String name,
        String unit,
        long totalIn,
        long totalOut,
        long movementCount) {
}
