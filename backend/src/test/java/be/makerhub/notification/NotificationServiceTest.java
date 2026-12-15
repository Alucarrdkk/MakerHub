package be.makerhub.notification;

import static be.makerhub.notification.NotificationTestData.NOW;
import static be.makerhub.notification.NotificationTestData.TODAY;
import static be.makerhub.notification.NotificationTestData.forecast;
import static be.makerhub.notification.NotificationTestData.order;
import static be.makerhub.notification.NotificationTestData.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.notification.dto.NotificationResponse;
import be.makerhub.product.Product;
import be.makerhub.user.Role;

/**
 * Tests unitaires de NotificationService (repository simulé, horloge fixe) : franchissement du seuil,
 * anti-doublon tant qu'une notification non lue existe, nouvelle notification une fois la précédente lue.
 */
@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;

    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        notificationService = new NotificationService(notificationRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    // --- Seuil minimum (seuil = 5) ---

    @Test
    void threshold_fromAboveToExactlyThreshold_createsNotification() {
        // Sortie de 7 : 12 → 5
        Product product = product(1L, "PLA blanc", "bobine", 5, 5, 4);

        notificationService.notifyIfThresholdReached(product, 12);

        Notification saved = capturedNotification();
        assertThat(saved.getType()).isEqualTo(NotificationType.THRESHOLD_REACHED);
        assertThat(saved.getProductId()).isEqualTo(1L);
        assertThat(saved.getPurchaseOrderId()).isNull();
        assertThat(saved.isRead()).isFalse();
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getMessage()).isEqualTo("Seuil minimum atteint pour « PLA blanc » : stock 5 bobine (seuil 5).");
    }

    @Test
    void threshold_fromAboveToBelowThreshold_createsNotification() {
        // Sortie de 4 : 6 → 2
        notificationService.notifyIfThresholdReached(product(1L, "PLA blanc", "bobine", 2, 5, 4), 6);

        verify(notificationRepository).save(any(Notification.class));
    }

    @Test
    void threshold_alreadyBelowBeforeExit_createsNothing() {
        // Sortie de 1 : 4 → 3, le seuil était déjà franchi
        notificationService.notifyIfThresholdReached(product(1L, "PLA blanc", "bobine", 3, 5, 4), 4);

        verify(notificationRepository, never()).save(any());
    }

    @Test
    void threshold_entry_createsNothing() {
        // Entrée de 3 : 4 → 7 (une entrée ne fait jamais baisser le stock)
        notificationService.notifyIfThresholdReached(product(1L, "PLA blanc", "bobine", 7, 5, 4), 4);

        verify(notificationRepository, never()).save(any());
    }

    @Test
    void threshold_exitStayingAboveThreshold_createsNothing() {
        // Sortie de 2 : 12 → 10
        notificationService.notifyIfThresholdReached(product(1L, "PLA blanc", "bobine", 10, 5, 4), 12);

        verify(notificationRepository, never()).save(any());
    }

    // --- Anti-doublon ---

    @Test
    void threshold_withUnreadNotificationForSameProduct_createsNothing() {
        when(notificationRepository.existsByTypeAndProductIdAndReadFalse(NotificationType.THRESHOLD_REACHED, 1L))
                .thenReturn(true);

        notificationService.notifyIfThresholdReached(product(1L, "PLA blanc", "bobine", 5, 5, 4), 12);

        verify(notificationRepository, never()).save(any());
    }

    @Test
    void stockout_withUnreadNotification_createsNothingAndReturnsFalse() {
        when(notificationRepository.existsByTypeAndProductIdAndReadFalse(NotificationType.STOCKOUT_FORECAST, 2L))
                .thenReturn(true);

        boolean created = notificationService.notifyStockoutForecast(
                forecast(product(2L, "ESP32", "pièce", 4, 10, 10), ForecastStatus.CRITICAL, TODAY.plusDays(8)));

        assertThat(created).isFalse();
        verify(notificationRepository, never()).save(any());
    }

    /** La recherche porte sur les NON LUES : une notification déjà lue n'empêche pas un rappel. */
    @Test
    void stockout_afterPreviousWasRead_createsReminder() {
        when(notificationRepository.existsByTypeAndProductIdAndReadFalse(NotificationType.STOCKOUT_FORECAST, 2L))
                .thenReturn(false);

        boolean created = notificationService.notifyStockoutForecast(
                forecast(product(2L, "ESP32", "pièce", 4, 10, 10), ForecastStatus.CRITICAL, TODAY.plusDays(8)));

        assertThat(created).isTrue();
        assertThat(capturedNotification().getType()).isEqualTo(NotificationType.STOCKOUT_FORECAST);
    }

    @Test
    void lateDelivery_createsNotificationLinkedToOrder() {
        boolean created = notificationService.notifyLateDelivery(order(7L, "BC-2026-0001", TODAY.minusDays(2), true));

        assertThat(created).isTrue();
        Notification saved = capturedNotification();
        assertThat(saved.getType()).isEqualTo(NotificationType.LATE_DELIVERY);
        assertThat(saved.getPurchaseOrderId()).isEqualTo(7L);
        assertThat(saved.getProductId()).isNull();
        // Alerte commune : visible par tous les rôles
        assertThat(saved.getTargetRole()).isNull();
    }

    @Test
    void lateDelivery_withUnreadNotificationForSameOrder_createsNothing() {
        when(notificationRepository.existsByTypeAndPurchaseOrderIdAndReadFalse(NotificationType.LATE_DELIVERY, 7L))
                .thenReturn(true);

        assertThat(notificationService.notifyLateDelivery(order(7L, "BC-2026-0001", TODAY.minusDays(2), true))).isFalse();
        verify(notificationRepository, never()).save(any());
    }

    // --- Lecture ---

    @Test
    void markAsRead_isIdempotent() {
        Notification notification = Notification.forProduct(NotificationType.THRESHOLD_REACHED, "Message", 1L, NOW);
        when(notificationRepository.findVisibleById(3L, Role.MAGASINIER)).thenReturn(Optional.of(notification));

        notificationService.markAsRead(3L, Role.MAGASINIER);
        NotificationResponse response = notificationService.markAsRead(3L, Role.MAGASINIER);

        assertThat(response.read()).isTrue();
    }

    @Test
    void markAsRead_unknownNotification_throwsResourceNotFoundException() {
        // Absente ou destinée à l'autre rôle : la lecture filtrée ne la trouve pas
        when(notificationRepository.findVisibleById(99L, Role.MAGASINIER)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> notificationService.markAsRead(99L, Role.MAGASINIER))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Notification introuvable (id 99)");
    }

    private Notification capturedNotification() {
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        return captor.getValue();
    }
}
