package be.makerhub.supplier;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Accès à la table suppliers. Les requêtes sont générées par Spring Data à partir du nom des méthodes.
 */
public interface SupplierRepository extends JpaRepository<Supplier, Long> {

    List<Supplier> findAllByOrderByNameAsc();

    /** Fournisseurs dont le nom contient le texte donné, sans tenir compte de la casse, triés par nom. */
    List<Supplier> findByNameContainingIgnoreCaseOrderByNameAsc(String text);

    // IgnoreCase : même règle que l'index unique sur lower(name) en base
    boolean existsByNameIgnoreCase(String name);

    /** Le nom est-il déjà porté par un AUTRE fournisseur ? (utile en modification, où l'on garde son propre nom) */
    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
