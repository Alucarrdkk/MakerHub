package be.makerhub.stock;

/**
 * Total des sorties (OUT) d'un produit sur une période, résultat de la requête agrégée
 * StockMovementRepository.sumOutflowsByProductSince (une ligne par produit).
 */
public record ProductOutflow(Long productId, long totalQuantity) {
}
