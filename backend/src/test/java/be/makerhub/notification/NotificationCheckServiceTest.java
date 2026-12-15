package be.makerhub.notification;

import static be.makerhub.notification.NotificationTestData.TODAY;
import static be.makerhub.notification.NotificationTestData.forecast;
import static be.makerhub.notification.NotificationTestData.order;
import static be.makerhub.notification.NotificationTestData.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Tests unitaires de la vérification périodique : seuls les produits CRITICAL / OUT_OF_STOCK et les bons
 * en retard donnent une notification ; le total ne compte que les notifications réellement créées.
 */
@ExtendWith(MockitoExtension.class)
class NotificationCheckServiceTest {

    @Mock
    private ForecastService forecastService;

    @Mock
    private PurchaseOrderService purchaseOrderService;

    @Mock
    private NotificationService notificationService;

    // Verrou de sérialisation des vérifications (simulé : testé sur une vraie base dans NotificationConcurrencyIntegrationTest)
    @Mock
    private NotificationRepository notificationRepository;

    @InjectMocks
    private NotificationCheckService notificationCheckService;

    private final ProductForecast outOfStock =
            forecast(product(1L, "TPU rouge", "bobine", 0, 2, 4), ForecastStatus.OUT_OF_STOCK, TODAY);
    private final ProductForecast critical =
            forecast(product(2L, "ESP32", "pièce", 4, 10, 10), ForecastStatus.CRITICAL, TODAY.plusDays(8));
    private final ProductForecast toOrder =
            forecast(product(3L, "PLA blanc", "bobine", 3, 5, 4), ForecastStatus.TO_ORDER, TODAY.plusDays(6));
    private final ProductForecast ok = forecast(product(4L, "PLA noir", "bobine", 12, 5, 4), ForecastStatus.OK, null);

    private final PurchaseOrderSummary lateOrder = order(10L, "BC-2026-0001", TODAY.minusDays(2), true);
    private final PurchaseOrderSummary onTimeOrder = order(11L, "BC-2026-0002", TODAY.plusDays(1), false);

    @Test
    void checkNow_notifiesCriticalAndOutOfStockProductsAndLateOrdersOnly() {
        when(forecastService.calculateAll()).thenReturn(List.of(outOfStock, critical, toOrder, ok));
        when(purchaseOrderService.findAwaitingDelivery()).thenReturn(List.of(lateOrder, onTimeOrder));
        when(notificationService.notifyStockoutForecast(any())).thenReturn(true);
        when(notificationService.notifyLateDelivery(any())).thenReturn(true);

        int created = notificationCheckService.checkNow();

        assertThat(created).isEqualTo(3);
        verify(notificationRepository).acquireTransactionLock(NotificationCheckService.CHECK_LOCK_KEY);
        verify(notificationService).notifyStockoutForecast(outOfStock);
        verify(notificationService).notifyStockoutForecast(critical);
        verify(notificationService, never()).notifyStockoutForecast(toOrder);
        verify(notificationService, never()).notifyStockoutForecast(ok);
        verify(notificationService).notifyLateDelivery(lateOrder);
        verify(notificationService, never()).notifyLateDelivery(onTimeOrder);
    }

    /** Situation déjà signalée par une notification non lue : rien n'est créé, rien n'est compté. */
    @Test
    void checkNow_withExistingUnreadNotifications_countsOnlyCreatedOnes() {
        when(forecastService.calculateAll()).thenReturn(List.of(outOfStock, critical));
        when(purchaseOrderService.findAwaitingDelivery()).thenReturn(List.of(lateOrder));
        when(notificationService.notifyStockoutForecast(outOfStock)).thenReturn(false);
        when(notificationService.notifyStockoutForecast(critical)).thenReturn(true);
        when(notificationService.notifyLateDelivery(lateOrder)).thenReturn(false);

        assertThat(notificationCheckService.checkNow()).isEqualTo(1);
    }

    @Test
    void checkNow_withNothingToReport_createsNothing() {
        when(forecastService.calculateAll()).thenReturn(List.of(toOrder, ok));
        when(purchaseOrderService.findAwaitingDelivery()).thenReturn(List.of(onTimeOrder));

        assertThat(notificationCheckService.checkNow()).isZero();
        verify(notificationService, never()).notifyStockoutForecast(any());
        verify(notificationService, never()).notifyLateDelivery(any());
    }
}
