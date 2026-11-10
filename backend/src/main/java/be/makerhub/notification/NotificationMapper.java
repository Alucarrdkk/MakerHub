package be.makerhub.notification;

import be.makerhub.notification.dto.NotificationResponse;

/**
 * Conversion entité → DTO, écrite à la main pour rester simple à lire.
 */
public final class NotificationMapper {

    private NotificationMapper() {
    }

    public static NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getType(),
                notification.getMessage(),
                notification.getProductId(),
                notification.getPurchaseOrderId(),
                notification.isRead(),
                notification.getCreatedAt());
    }
}
