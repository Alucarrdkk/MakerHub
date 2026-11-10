package be.makerhub.order;

/**
 * Quantité d'un produit déjà commandée mais pas encore livrée (commandé − reçu, sur les bons en attente
 * de livraison), résultat de la requête agrégée PurchaseOrderLineRepository.sumQuantityOnOrderByProduct.
 */
public record QuantityOnOrder(Long productId, long quantity) {
}
