package be.makerhub.stock;

/**
 * Entrées et sorties d'un produit sur une période (quantités dans l'unité du produit, et nombre de mouvements),
 * résultat de la requête agrégée StockMovementRepository.sumTotalsByProductBetween (une ligne par produit
 * ayant bougé). Sert au bilan du rapport hebdomadaire.
 */
public record ProductMovementTotals(
        Long productId,
        String sku,
        String name,
        String unit,
        long totalIn,
        long totalOut,
        long inCount,
        long outCount) {

    /** Nombre total de mouvements du produit sur la période (entrées et sorties). */
    public long movementCount() {
        return inCount + outCount;
    }
}
