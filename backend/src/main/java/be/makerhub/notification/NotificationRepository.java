package be.makerhub.notification;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/**
 * Accès à la table notifications.
 */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /**
     * Notifications des plus récentes aux plus anciennes ; unreadOnly = true ne garde que les non lues.
     * L'id départage deux notifications créées au même instant, pour un ordre stable entre les pages.
     * Spring Data déduit lui-même la requête de comptage (count) nécessaire à la pagination.
     */
    @Query("""
            select n from Notification n
            where (:unreadOnly = false or n.read = false)
            order by n.createdAt desc, n.id desc
            """)
    Page<Notification> search(boolean unreadOnly, Pageable pageable);

    /** Nombre affiché sur la cloche du menu. */
    long countByReadFalse();

    /** Anti-doublon des alertes de stock : existe-t-il déjà une notification NON LUE de ce type pour ce produit ? */
    boolean existsByTypeAndProductIdAndReadFalse(NotificationType type, Long productId);

    /** Anti-doublon des retards : existe-t-il déjà une notification NON LUE de ce type pour ce bon ? */
    boolean existsByTypeAndPurchaseOrderIdAndReadFalse(NotificationType type, Long purchaseOrderId);

    /**
     * Marque toutes les notifications non lues comme lues, en UNE requête UPDATE (au lieu de les charger
     * une à une). clearAutomatically : les notifications déjà chargées dans la session sont oubliées,
     * pour qu'une relecture dans la même transaction voie bien leur nouvel état.
     *
     * @return nombre de notifications passées à « lue »
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Notification n set n.read = true where n.read = false")
    int markAllAsRead();

    /**
     * Verrou « applicatif » de PostgreSQL (pg_advisory_xact_lock) : une seule transaction à la fois peut
     * le détenir pour une clé donnée, et il est libéré automatiquement à la fin de la transaction.
     * Sert à exécuter les vérifications l'une après l'autre (voir NotificationCheckService).
     * La fonction ne renvoie rien (void) : le count(*) autour donne simplement un résultat lisible par JPA.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(:lockKey)) as acquired_lock", nativeQuery = true)
    long acquireTransactionLock(long lockKey);
}
