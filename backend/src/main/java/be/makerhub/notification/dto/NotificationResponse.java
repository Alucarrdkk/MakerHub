package be.makerhub.notification.dto;

import java.time.Instant;

import be.makerhub.notification.NotificationType;

/**
 * Notification telle qu'elle est renvoyée par l'API.
 * productId est renseigné pour THRESHOLD_REACHED et STOCKOUT_FORECAST, purchaseOrderId pour LATE_DELIVERY ;
 * l'autre vaut null. createdAt est au format ISO-8601 en UTC.
 */
public record NotificationResponse(
        Long id,
        NotificationType type,
        String message,
        Long productId,
        Long purchaseOrderId,
        boolean read,
        Instant createdAt) {
}
