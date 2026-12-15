package be.makerhub.notification;

import java.time.Clock;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.PageResponse;
import be.makerhub.common.Pagination;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.notification.dto.NotificationResponse;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.Product;
import be.makerhub.user.Role;

/**
 * Création et consultation des notifications.
 *
 * Ce service ne dépend que de son repository et de l'horloge : StockMovementService et le circuit
 * d'approbation des bons peuvent donc l'appeler sans créer de cycle entre les beans. La vérification
 * périodique, qui a besoin des prévisions et des bons de commande, est dans un service à part
 * (NotificationCheckService).
 *
 * Visibilité : la consultation et le marquage « lue » ne portent que sur les notifications visibles par le
 * rôle connecté (communes à tous, ou destinées à ce rôle). Sinon le magasinier qui fait « Tout marquer comme
 * lu » effacerait la demande d'approbation destinée au responsable.
 *
 * Anti-doublon : aucune notification n'est créée s'il en existe déjà une NON LUE du même type pour le même
 * produit (ou le même bon). Une fois lue, une nouvelle pourra être créée à la vérification suivante si la
 * situation dure : elle sert alors de rappel.
 */
@Service
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final Clock clock;

    public NotificationService(NotificationRepository notificationRepository, Clock clock) {
        this.notificationRepository = notificationRepository;
        this.clock = clock;
    }

    /**
     * Notifications visibles par le rôle, des plus récentes aux plus anciennes ;
     * unreadOnly = true ne garde que les non lues.
     */
    public PageResponse<NotificationResponse> search(Role role, boolean unreadOnly, int page, int size) {
        return PageResponse.from(notificationRepository.search(role, unreadOnly, Pagination.pageRequest(page, size))
                .map(NotificationMapper::toResponse));
    }

    /** Nombre de notifications non lues visibles par le rôle. */
    public long countUnread(Role role) {
        return notificationRepository.countUnread(role);
    }

    /**
     * Marque une notification comme lue (sans effet si elle l'est déjà) ; 404 si elle n'existe pas ou n'est
     * pas visible par le rôle (même réponse : on ne révèle pas l'existence d'une notification de l'autre rôle).
     */
    @Transactional
    public NotificationResponse markAsRead(Long id, Role role) {
        Notification notification = notificationRepository.findVisibleById(id, role)
                .orElseThrow(() -> new ResourceNotFoundException("Notification introuvable (id " + id + ")"));
        notification.markAsRead();
        return NotificationMapper.toResponse(notification);
    }

    /** @return nombre de notifications visibles par le rôle qui viennent de passer à « lue » */
    @Transactional
    public int markAllAsRead(Role role) {
        return notificationRepository.markAllAsRead(role);
    }

    /**
     * Appelée par StockMovementService après CHAQUE mouvement, dans sa transaction : si le mouvement échoue,
     * la notification est annulée avec lui.
     * Alerte uniquement quand le seuil est FRANCHI : stock avant au-dessus du seuil, stock après au seuil
     * ou en dessous. Un produit déjà sous le seuil ne déclenche rien à chaque nouvelle sortie, et une entrée
     * ne peut jamais remplir la condition (elle ne fait pas baisser le stock).
     *
     * @param product     produit relu en base après le mouvement (son stock actuel est le stock après)
     * @param stockBefore stock juste avant le mouvement
     */
    @Transactional
    public void notifyIfThresholdReached(Product product, int stockBefore) {
        boolean wasAboveThreshold = stockBefore > product.getMinThreshold();
        if (wasAboveThreshold && product.isBelowThreshold()) {
            createForProduct(NotificationType.THRESHOLD_REACHED, product.getId(),
                    NotificationMessages.thresholdReached(product));
        }
    }

    /**
     * Alerte de rupture prévue pour un produit dont la prévision est CRITICAL ou OUT_OF_STOCK
     * (le choix des produits revient à l'appelant, NotificationCheckService).
     *
     * @return true si une notification a été créée, false si une notification non lue existait déjà
     */
    @Transactional
    public boolean notifyStockoutForecast(ProductForecast productForecast) {
        return createForProduct(NotificationType.STOCKOUT_FORECAST, productForecast.product().getId(),
                NotificationMessages.stockoutForecast(productForecast));
    }

    /**
     * Alerte de livraison en retard pour un bon (le choix des bons revient à l'appelant), visible par tous.
     *
     * @return true si une notification a été créée, false si une notification non lue existait déjà
     */
    @Transactional
    public boolean notifyLateDelivery(PurchaseOrderSummary order) {
        return createForPurchaseOrder(NotificationType.LATE_DELIVERY, order.id(),
                NotificationMessages.lateDelivery(order), null);
    }

    /**
     * Un bon vient d'être soumis à approbation : alerte destinée aux responsables.
     * Appelée dans la transaction de la soumission, sous le verrou du bon.
     *
     * @return true si une notification a été créée, false si une demande non lue existait déjà
     */
    @Transactional
    public boolean notifyApprovalRequested(PurchaseOrderDetail order) {
        return createForPurchaseOrder(NotificationType.APPROVAL_REQUESTED, order.id(),
                NotificationMessages.approvalRequested(order), Role.RESPONSABLE);
    }

    /** Un bon soumis vient d'être approuvé : information destinée aux magasiniers. */
    @Transactional
    public boolean notifyOrderApproved(PurchaseOrderDetail order) {
        return createForPurchaseOrder(NotificationType.ORDER_APPROVED, order.id(),
                NotificationMessages.orderApproved(order), Role.MAGASINIER);
    }

    /** Un bon soumis vient d'être refusé : information destinée aux magasiniers (le motif est dans le bon). */
    @Transactional
    public boolean notifyOrderRejected(PurchaseOrderDetail order) {
        return createForPurchaseOrder(NotificationType.ORDER_REJECTED, order.id(),
                NotificationMessages.orderRejected(order), Role.MAGASINIER);
    }

    /**
     * L'action demandée par ces notifications est faite (ex. demande d'approbation traitée) : les notifications
     * non lues de ce type pour ce bon passent à « lue », pour tous. Effet voulu : après un refus puis une
     * nouvelle soumission, la nouvelle demande n'est pas bloquée par l'anti-doublon.
     */
    @Transactional
    public void markOrderNotificationsAsRead(Long purchaseOrderId, NotificationType type) {
        notificationRepository.markReadByPurchaseOrderAndType(purchaseOrderId, type);
    }

    private boolean createForProduct(NotificationType type, Long productId, String message) {
        if (notificationRepository.existsByTypeAndProductIdAndReadFalse(type, productId)) {
            return false;
        }
        notificationRepository.save(Notification.forProduct(type, message, productId, clock.instant()));
        return true;
    }

    /** @param targetRole destinataire ; null = visible par tous */
    private boolean createForPurchaseOrder(NotificationType type, Long purchaseOrderId, String message, Role targetRole) {
        if (notificationRepository.existsByTypeAndPurchaseOrderIdAndReadFalse(type, purchaseOrderId)) {
            return false;
        }
        notificationRepository.save(Notification.forPurchaseOrder(type, message, purchaseOrderId, targetRole,
                clock.instant()));
        return true;
    }
}
