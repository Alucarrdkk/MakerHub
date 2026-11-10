package be.makerhub.stock;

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
}
