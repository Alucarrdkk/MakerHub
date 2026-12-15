package be.makerhub.order;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Accès à la table purchase_order_lines. Les lignes sont enregistrées avec leur bon (cascade) :
 * ce repository ne sert qu'aux lectures transversales, tous bons confondus.
 */
public interface PurchaseOrderLineRepository extends JpaRepository<PurchaseOrderLine, Long> {

    /** Sert à refuser la suppression d'un produit présent dans un bon de commande. */
    boolean existsByProductId(Long productId);

    /**
     * Quantité restant à livrer de chaque produit (commandé − reçu) sur les bons des statuts donnés.
     * UNE seule requête agrégée (GROUP BY) pour tous les produits, au lieu d'une requête par produit.
     * Un produit sans commande en cours n'apparaît pas dans le résultat (quantité 0 pour l'appelant).
     */
    @Query("""
            select new be.makerhub.order.QuantityOnOrder(l.product.id, sum(l.quantityOrdered - l.quantityReceived))
            from PurchaseOrderLine l
            where l.purchaseOrder.status in :statuses
            group by l.product.id
            """)
    List<QuantityOnOrder> sumQuantityOnOrderByProduct(Collection<PurchaseOrderStatus> statuses);

    /**
     * Nombre de lignes et montant total (Σ prix unitaire × quantité commandée) de chacun des bons donnés.
     * UNE seule requête agrégée pour toute une page de bons, au lieu de charger leurs lignes (ou d'une
     * requête par bon). Un bon sans ligne n'apparaît pas dans le résultat (0 ligne, 0 € pour l'appelant).
     */
    @Query("""
            select new be.makerhub.order.OrderLineTotals(l.purchaseOrder.id, count(l), sum(l.unitPrice * l.quantityOrdered))
            from PurchaseOrderLine l
            where l.purchaseOrder.id in :orderIds
            group by l.purchaseOrder.id
            """)
    List<OrderLineTotals> sumTotalsByOrder(Collection<Long> orderIds);
}
