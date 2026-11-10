package be.makerhub.product;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Accès à la table products. Les requêtes sont générées par Spring Data à partir du nom des méthodes.
 *
 * @EntityGraph("supplier") ajoute une jointure vers le fournisseur dans la même requête SQL :
 * sans lui, afficher le nom du fournisseur de N produits déclencherait N requêtes supplémentaires (problème N+1).
 */
public interface ProductRepository extends JpaRepository<Product, Long> {

    @EntityGraph(attributePaths = "supplier")
    List<Product> findAllByOrderByNameAsc();

    // Redéfini uniquement pour charger le fournisseur dans la même requête, comme la liste
    @Override
    @EntityGraph(attributePaths = "supplier")
    Optional<Product> findById(Long id);

    /**
     * Recherche « contient », insensible à la casse, sur la référence OU le nom.
     * Spring Data échappe lui-même les caractères spéciaux du LIKE (% et _) saisis par l'utilisateur.
     */
    @EntityGraph(attributePaths = "supplier")
    List<Product> findBySkuContainingIgnoreCaseOrNameContainingIgnoreCaseOrderByNameAsc(String sku, String name);

    // IgnoreCase : même règle que l'index unique sur lower(sku) en base
    boolean existsBySkuIgnoreCase(String sku);

    /** La référence est-elle déjà portée par un AUTRE produit ? (utile en modification) */
    boolean existsBySkuIgnoreCaseAndIdNot(String sku, Long id);

    /** Sert à refuser la suppression d'un fournisseur qui a encore des produits. */
    boolean existsBySupplierId(Long supplierId);
}
