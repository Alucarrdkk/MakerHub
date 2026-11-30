package be.makerhub.notification;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import be.makerhub.user.Role;

/**
 * Accès à la table notifications.
 *
 * Visibilité pour un rôle : une notification sans destinataire (targetRole null) est vue par tous, une
 * notification ciblée seulement par son rôle. La même condition est écrite dans chaque requête de lecture
 * ou de marquage « lue » faite pour l'utilisateur connecté (liste, compteur, tout marquer, une notification).
 */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /**
     * Notifications visibles par le rôle, des plus récentes aux plus anciennes ; unreadOnly = true ne garde
     * que les non lues. L'id départage deux notifications créées au même instant, pour un ordre stable entre
     * les pages. Spring Data déduit lui-même la requête de comptage (count) nécessaire à la pagination.
     */
    @Query("""
            select n from Notification n
            where (n.targetRole is null or n.targetRole = :role)
              and (:unreadOnly = false or n.read = false)
            order by n.createdAt desc, n.id desc
            """)
    Page<Notification> search(Role role, boolean unreadOnly, Pageable pageable);

    /** Nombre de notifications non lues visibles par le rôle (cloche du menu, tableau de bord). */
    @Query("""
            select count(n) from Notification n
            where (n.targetRole is null or n.targetRole = :role)
              and n.read = false
            """)
    long countUnread(Role role);

    /** Une notification si elle est visible par le rôle : sinon vide, comme si elle n'existait pas (404). */
    @Query("""
            select n from Notification n
            where n.id = :id
              and (n.targetRole is null or n.targetRole = :role)
            """)
    Optional<Notification> findVisibleById(Long id, Role role);

    /** Anti-doublon des alertes de stock : existe-t-il déjà une notification NON LUE de ce type pour ce produit ? */
    boolean existsByTypeAndProductIdAndReadFalse(NotificationType type, Long productId);

    /** Anti-doublon des retards : existe-t-il déjà une notification NON LUE de ce type pour ce bon ? */
    boolean existsByTypeAndPurchaseOrderIdAndReadFalse(NotificationType type, Long purchaseOrderId);

    /**
     * Marque comme lues toutes les notifications non lues VISIBLES par le rôle, en UNE requête UPDATE (au lieu
     * de les charger une à une) : celles destinées à l'autre rôle ne sont pas touchées.
     * clearAutomatically : les notifications déjà chargées dans la session sont oubliées, pour qu'une
     * relecture dans la même transaction voie bien leur nouvel état (cette requête est seule dans sa transaction).
     *
     * @return nombre de notifications passées à « lue »
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Notification n set n.read = true
            where n.read = false
              and (n.targetRole is null or n.targetRole = :role)
            """)
    int markAllAsRead(Role role);

    /**
     * Marque lues les notifications non lues d'un type pour un bon : l'action qu'elles demandaient est faite
     * (ex. demande d'approbation traitée). Exécutée DANS la transaction d'une action sur le bon.
     *
     * PAS de clearAutomatically : vider le contexte de persistance détacherait le bon en cours de modification
     * dans la même transaction, et son nouveau statut ne serait jamais enregistré. flushAutomatically envoie
     * d'abord les changements en attente, pour que l'UPDATE s'exécute après eux.
     *
     * @return nombre de notifications passées à « lue »
     */
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            update Notification n set n.read = true
            where n.read = false
              and n.type = :type
              and n.purchaseOrderId = :purchaseOrderId
            """)
    int markReadByPurchaseOrderAndType(Long purchaseOrderId, NotificationType type);

    /**
     * Verrou « applicatif » de PostgreSQL (pg_advisory_xact_lock) : une seule transaction à la fois peut
     * le détenir pour une clé donnée, et il est libéré automatiquement à la fin de la transaction.
     * Sert à exécuter les vérifications l'une après l'autre (voir NotificationCheckService).
     * La fonction ne renvoie rien (void) : le count(*) autour donne simplement un résultat lisible par JPA.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(:lockKey)) as acquired_lock", nativeQuery = true)
    long acquireTransactionLock(long lockKey);
}
