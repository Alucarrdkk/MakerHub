package be.makerhub.stock;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Accès à la table stock_movements.
 */
public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

    /**
     * Historique filtré, du plus récent au plus ancien. Chaque filtre est facultatif : un paramètre null
     * le désactive, ce qui évite d'écrire une méthode par combinaison de filtres.
     * L'id départage deux mouvements enregistrés au même instant, pour un ordre toujours stable entre les pages.
     *
     * @EntityGraph charge le produit et l'auteur dans la même requête que la page (sinon N+1 requêtes).
     * Spring Data déduit lui-même la requête de comptage (count) nécessaire à la pagination.
     */
    @EntityGraph(attributePaths = {"product", "createdBy"})
    @Query("""
            select m from StockMovement m
            where (:productId is null or m.product.id = :productId)
              and (:type is null or m.type = :type)
            order by m.createdAt desc, m.id desc
            """)
    Page<StockMovement> search(Long productId, MovementType type, Pageable pageable);

    /** Sert à refuser la suppression d'un produit qui a un historique de mouvements. */
    boolean existsByProductId(Long productId);

    /**
     * Total des sorties (OUT) de chaque produit depuis un instant donné, base du calcul de consommation.
     * UNE seule requête agrégée (GROUP BY) pour tous les produits, au lieu d'une requête par produit.
     * productId est facultatif : null = tous les produits, sinon seulement celui-ci.
     * Un produit sans sortie sur la période n'apparaît pas dans le résultat (total = 0 pour l'appelant).
     * Index de la migration V3 : pour un seul produit, idx_stock_movements_product_created_at
     * (product_id, created_at) ; pour tous les produits (productId null), le filtre sur la date
     * peut s'appuyer sur idx_stock_movements_created_at.
     */
    @Query("""
            select new be.makerhub.stock.ProductOutflow(m.product.id, sum(m.quantity))
            from StockMovement m
            where m.type = be.makerhub.stock.MovementType.OUT
              and m.createdAt >= :since
              and (:productId is null or m.product.id = :productId)
            group by m.product.id
            """)
    List<ProductOutflow> sumOutflowsByProductSince(Long productId, Instant since);

    /**
     * Entrées et sorties (quantités et nombres de mouvements) de chaque produit sur la période [from, to[,
     * triés par nom. UNE seule requête agrégée (même principe que sumOutflowsByProductSince) : les « case when »
     * répartissent quantités et comptages selon le type dans la même ligne. Un produit sans mouvement n'apparaît pas.
     * Le filtre sur la date peut s'appuyer sur l'index idx_stock_movements_created_at (migration V3).
     */
    @Query("""
            select new be.makerhub.stock.ProductMovementTotals(p.id, p.sku, p.name, p.unit,
                   sum(case when m.type = be.makerhub.stock.MovementType.IN then m.quantity else 0 end),
                   sum(case when m.type = be.makerhub.stock.MovementType.OUT then m.quantity else 0 end),
                   sum(case when m.type = be.makerhub.stock.MovementType.IN then 1 else 0 end),
                   sum(case when m.type = be.makerhub.stock.MovementType.OUT then 1 else 0 end))
            from StockMovement m join m.product p
            where m.createdAt >= :from and m.createdAt < :to
            group by p.id, p.sku, p.name, p.unit
            order by p.name
            """)
    List<ProductMovementTotals> sumTotalsByProductBetween(Instant from, Instant to);
}
