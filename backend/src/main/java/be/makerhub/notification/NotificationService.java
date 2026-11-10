package be.makerhub.notification;

import java.time.Clock;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.PageResponse;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.notification.dto.NotificationResponse;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.Product;

/**
 * Création et consultation des notifications.
 *
 * Ce service ne dépend que de son repository et de l'horloge : StockMovementService peut donc l'appeler
 * sans créer de cycle entre les beans. La vérification périodique, qui a besoin des prévisions et des
 * bons de commande, est dans un service à part (NotificationCheckService).
 *
 * Anti-doublon : aucune notification n'est créée s'il en existe déjà une NON LUE du même type pour le même
 * produit (ou le même bon). Une fois lue, une nouvelle pourra être créée à la vérification suivante si la
 * situation dure : elle sert alors de rappel.
 */
@Service
@Transactional(readOnly = true)
public class NotificationService {

    /** Taille de page maximale : protège la base et le navigateur d'une demande démesurée. */
    static final int MAX_PAGE_SIZE = 100;

    private final NotificationRepository notificationRepository;
    private final Clock clock;

    public NotificationService(NotificationRepository notificationRepository, Clock clock) {
        this.notificationRepository = notificationRepository;
        this.clock = clock;
    }

    /** Notifications des plus récentes aux plus anciennes ; unreadOnly = true ne garde que les non lues. */
    public PageResponse<NotificationResponse> search(boolean unreadOnly, int page, int size) {
        // Valeurs hors bornes ramenées dans l'intervalle permis plutôt que refusées (comme les mouvements)
        PageRequest pageRequest = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        return PageResponse.from(notificationRepository.search(unreadOnly, pageRequest)
                .map(NotificationMapper::toResponse));
    }

    public long countUnread() {
        return notificationRepository.countByReadFalse();
    }

    /** Marque une notification comme lue (sans effet si elle l'est déjà) ; 404 si elle n'existe pas. */
    @Transactional
    public NotificationResponse markAsRead(Long id) {
        Notification notification = notificationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Notification introuvable (id " + id + ")"));
        notification.markAsRead();
        return NotificationMapper.toResponse(notification);
    }

    /** @return nombre de notifications qui viennent de passer à « lue » */
    @Transactional
    public int markAllAsRead() {
        return notificationRepository.markAllAsRead();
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
     * Alerte de livraison en retard pour un bon (le choix des bons revient à l'appelant).
     *
     * @return true si une notification a été créée, false si une notification non lue existait déjà
     */
    @Transactional
    public boolean notifyLateDelivery(PurchaseOrderSummary order) {
        if (notificationRepository.existsByTypeAndPurchaseOrderIdAndReadFalse(NotificationType.LATE_DELIVERY, order.id())) {
            return false;
        }
        notificationRepository.save(Notification.forPurchaseOrder(NotificationType.LATE_DELIVERY,
                NotificationMessages.lateDelivery(order), order.id(), clock.instant()));
        return true;
    }

    private boolean createForProduct(NotificationType type, Long productId, String message) {
        if (notificationRepository.existsByTypeAndProductIdAndReadFalse(type, productId)) {
            return false;
        }
        notificationRepository.save(Notification.forProduct(type, message, productId, clock.instant()));
        return true;
    }
}
