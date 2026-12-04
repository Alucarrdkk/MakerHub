package be.makerhub.order;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/**
 * Accès à la table purchase_orders.
 *
 * Les @EntityGraph chargent, dans la même requête SQL que les bons, tout ce que l'API affiche
 * (fournisseur, lignes, produits des lignes) : sans eux, chaque bon déclencherait des requêtes
 * supplémentaires (problème N+1), et la lecture échouerait hors transaction (open-in-view désactivé).
 */
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {

    /**
     * Une page de bons, du plus récent au plus ancien (l'id départage deux bons créés au même instant,
     * pour un ordre stable entre les pages). Chaque filtre est facultatif (null = désactivé) :
     * status, et pattern, motif LIKE déjà préparé par le service (minuscules, entouré de %, caractères
     * spéciaux échappés par \), cherché dans la référence OU le nom du fournisseur. La clause ESCAPE est
     * écrite explicitement : la requête ne dépend ainsi pas du caractère d'échappement par défaut de la base
     * (\ pour PostgreSQL, mais aucun pour d'autres).
     *
     * Seul le fournisseur est chargé avec la page (relation « un seul » : la pagination reste faite par
     * la base, en LIMIT/OFFSET). Les lignes ne sont PAS chargées : la liste n'affiche que leur nombre et
     * le montant total, obtenus par une requête agrégée séparée (PurchaseOrderLineRepository.sumTotalsByOrder).
     * Charger une collection avec une page alourdit la lecture et, selon la requête, peut forcer Hibernate
     * à paginer en mémoire (refusé par la configuration, voir application.yaml).
     * Spring Data déduit lui-même la requête de comptage (count) nécessaire à la pagination.
     */
    @EntityGraph(attributePaths = "supplier")
    @Query("""
            select o from PurchaseOrder o
            where (:status is null or o.status = :status)
              and (:pattern is null
                   or lower(o.reference) like :pattern escape '\\'
                   or lower(o.supplier.name) like :pattern escape '\\')
            order by o.createdAt desc, o.id desc
            """)
    Page<PurchaseOrder> search(PurchaseOrderStatus status, String pattern, Pageable pageable);

    /**
     * Un bon avec tout son détail : fournisseur, auteurs (création, soumission, validation, refus), lignes
     * et produits des lignes.
     */
    @EntityGraph(attributePaths = {"supplier", "createdBy", "submittedBy", "validatedBy", "rejectedBy",
            "lines", "lines.product"})
    @Query("select o from PurchaseOrder o where o.id = :id")
    Optional<PurchaseOrder> findDetailById(Long id);

    /**
     * Bons des statuts donnés, du plus récent au plus ancien, avec leurs lignes. Les propositions automatiques
     * lisent ainsi les bons en préparation (PurchaseOrderStatus.IN_PREPARATION) : les produits déjà prévus,
     * et le brouillon à compléter de chaque fournisseur.
     */
    @EntityGraph(attributePaths = {"supplier", "lines"})
    @Query("""
            select o from PurchaseOrder o
            where o.status in :statuses
            order by o.createdAt desc, o.id desc
            """)
    List<PurchaseOrder> findByStatusesNewestFirst(Collection<PurchaseOrderStatus> statuses);

    /**
     * VERROUILLE (SELECT … FOR UPDATE) les bons des statuts donnés jusqu'à la fin de la transaction, et les
     * charge avec leur statut réel. Utilisé par la génération des propositions, AVANT toute autre lecture de ces
     * bons : un brouillon validé ou soumis par un autre poste pendant la génération est donc soit déjà vu avec
     * son nouveau statut, soit bloqué jusqu'à la fin de la génération (comme getOrderForUpdate pour un seul bon).
     * PostgreSQL réévalue le filtre de statut après l'attente : un bon qui vient de changer de statut est exclu.
     * Tri par id : les verrous sont toujours pris dans le même ordre. Sans @EntityGraph : PostgreSQL refuse de
     * verrouiller les tables jointes en LEFT JOIN ; les lignes sont chargées ensuite par findByIdsNewestFirst.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PurchaseOrder o where o.status in :statuses order by o.id")
    List<PurchaseOrder> lockByStatuses(Collection<PurchaseOrderStatus> statuses);

    /** Bons désignés, du plus récent au plus ancien, avec leur fournisseur et leurs lignes. */
    @EntityGraph(attributePaths = {"supplier", "lines"})
    @Query("""
            select o from PurchaseOrder o
            where o.id in :ids
            order by o.createdAt desc, o.id desc
            """)
    List<PurchaseOrder> findByIdsNewestFirst(Collection<Long> ids);

    /** Bons d'un fournisseur dans les statuts donnés, du plus récent au plus ancien (création manuelle d'un bon). */
    List<PurchaseOrder> findBySupplierIdAndStatusInOrderByCreatedAtDescIdDesc(Long supplierId,
                                                                             Collection<PurchaseOrderStatus> statuses);

    /**
     * Bons dont la livraison est attendue (statuts donnés par l'appelant : PurchaseOrderStatus.AWAITING_DELIVERY),
     * de la livraison prévue la plus proche (ou la plus dépassée) à la plus lointaine.
     * Les lignes sont chargées pour le nombre de lignes et le montant de chaque bon.
     */
    @EntityGraph(attributePaths = {"supplier", "lines"})
    @Query("""
            select o from PurchaseOrder o
            where o.status in :statuses
            order by o.expectedDeliveryDate asc, o.id asc
            """)
    List<PurchaseOrder> findByStatusesByExpectedDelivery(Collection<PurchaseOrderStatus> statuses);

    /**
     * Bons validés pendant une période [from, to[, du plus ancien au plus récent (bilan du rapport hebdomadaire).
     * Un bon validé puis annulé garde sa date de validation : le statut est renvoyé pour que l'appelant décide.
     * Les lignes sont chargées pour le nombre de lignes et le montant de chaque bon.
     */
    @EntityGraph(attributePaths = {"supplier", "lines"})
    @Query("""
            select o from PurchaseOrder o
            where o.validatedAt >= :from and o.validatedAt < :to
            order by o.validatedAt asc, o.id asc
            """)
    List<PurchaseOrder> findValidatedBetween(Instant from, Instant to);

    /** Bon désigné par sa référence (BC-AAAA-NNNN), sans tenir compte de la casse. */
    Optional<PurchaseOrder> findByReferenceIgnoreCase(String reference);

    /** Nombre de bons dans un statut (ex. brouillons du tableau de bord), sans les charger. */
    long countByStatus(PurchaseOrderStatus status);

    /**
     * Relit un bon en VERROUILLANT sa ligne (SELECT ... FOR UPDATE) jusqu'à la fin de la transaction.
     * Une seconde modification du même bon attend donc que la première soit terminée, puis relit son statut
     * à jour : sans ce verrou, une validation et un changement de quantité simultanés réussiraient tous deux,
     * laissant un bon VALIDÉ modifié après coup.
     * Sans @EntityGraph : PostgreSQL refuse de verrouiller les tables jointes en LEFT JOIN (lignes absentes) ;
     * le détail est chargé ensuite par findDetailById, une fois le verrou obtenu.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PurchaseOrder o where o.id = :id")
    Optional<PurchaseOrder> findByIdForUpdate(Long id);

    /**
     * Verrou « applicatif » de PostgreSQL (pg_advisory_xact_lock) : une seule transaction à la fois peut
     * le détenir pour une clé donnée, et il est libéré automatiquement à la fin de la transaction.
     * Sert à exécuter les générations de propositions l'une après l'autre (voir OrderProposalService).
     * La fonction ne renvoie rien (void) : le count(*) autour donne simplement un résultat lisible par JPA.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(:lockKey)) as acquired_lock", nativeQuery = true)
    long acquireTransactionLock(long lockKey);

    /** Sert à refuser la suppression d'un fournisseur qui a des bons de commande. */
    boolean existsBySupplierId(Long supplierId);

    /** Numéro suivant de la séquence des références (BC-AAAA-NNNN), unique même en cas de créations simultanées. */
    @Query(value = "select nextval('purchase_order_reference_seq')", nativeQuery = true)
    long nextReferenceNumber();
}
