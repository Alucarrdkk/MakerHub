package be.makerhub.product;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/**
 * Accès à la table products. Les requêtes sont générées par Spring Data à partir du nom des méthodes,
 * sauf la mise à jour du stock (addToStock), écrite à la main pour être atomique.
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

    /**
     * Seule écriture du stock dans toute l'application, appelée par StockMovementService.
     * Ajoute {@code delta} (négatif pour une sortie) au stock, sauf si le résultat deviendrait négatif.
     *
     * Le calcul est fait PAR LA BASE, en une seule instruction : PostgreSQL verrouille la ligne pendant
     * l'UPDATE, donc deux mouvements simultanés s'exécutent l'un après l'autre (le second voit le stock
     * déjà modifié par le premier). Aucun mouvement ne peut être perdu, et la condition du WHERE empêche
     * deux sorties concurrentes de rendre le stock négatif. Lire le stock en Java puis le réécrire
     * (lecture → calcul → écriture) ne donnerait pas cette garantie.
     *
     * SQL natif : la colonne current_stock est déclarée non modifiable (updatable = false) dans l'entité,
     * on s'adresse donc directement à la table, sans dépendre de la façon dont Hibernate traite ce réglage.
     * flushAutomatically envoie d'abord en base les modifications en attente de la session.
     * La session n'est volontairement PAS vidée (pas de clearAutomatically) : cela détacherait toutes les
     * entités de la transaction appelante (ex. un bon de commande en cours de réception) et leurs
     * modifications seraient perdues. C'est l'appelant qui relit le seul produit concerné.
     *
     * @return nombre de lignes modifiées : 1 si le stock a changé, 0 si le produit n'existe pas
     *         ou si le stock est insuffisant
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE products
            SET current_stock = current_stock + :delta
            WHERE id = :id AND current_stock + :delta >= 0
            """, nativeQuery = true)
    int addToStock(Long id, int delta);
}
