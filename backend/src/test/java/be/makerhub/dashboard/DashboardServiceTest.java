package be.makerhub.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.dashboard.dto.DashboardCounters;
import be.makerhub.dashboard.dto.DashboardResponse;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.notification.NotificationService;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.user.Role;

/**
 * Tests unitaires de l'assemblage du tableau de bord : compteurs, produits urgents (hors OK, ordre conservé,
 * 10 au plus), bons en cours et bons en retard. Les services sources sont simulés.
 */
@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-11-10");

    @Mock
    private ForecastService forecastService;

    @Mock
    private PurchaseOrderService purchaseOrderService;

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private DashboardService dashboardService;

    @Test
    void getDashboard_assemblesCountersAndLists() {
        // Déjà triées par urgence, comme les renvoie ForecastService.findAll
        List<ForecastResponse> forecasts = List.of(
                forecast("TPU", ForecastStatus.OUT_OF_STOCK),
                forecast("ESP32", ForecastStatus.CRITICAL),
                forecast("PLA blanc", ForecastStatus.TO_ORDER),
                forecast("Vis M4", ForecastStatus.TO_ORDER),
                forecast("PLA noir", ForecastStatus.OK));
        PurchaseOrderSummary late = order(1L, TODAY.minusDays(2), true);
        PurchaseOrderSummary onTime = order(2L, TODAY.plusDays(1), false);
        when(forecastService.findAll()).thenReturn(forecasts);
        when(purchaseOrderService.findAwaitingDelivery()).thenReturn(List.of(late, onTime));
        when(purchaseOrderService.countDrafts()).thenReturn(3L);
        when(purchaseOrderService.countPendingApproval()).thenReturn(4L);
        // Notifications non lues : celles visibles par le rôle connecté
        when(notificationService.countUnread(Role.RESPONSABLE)).thenReturn(5L);

        DashboardResponse dashboard = dashboardService.getDashboard(Role.RESPONSABLE);

        assertThat(dashboard.counters()).isEqualTo(new DashboardCounters(1, 1, 2, 3, 4, 2, 1, 5));
        assertThat(dashboard.criticalProducts()).extracting(ForecastResponse::name)
                .containsExactly("TPU", "ESP32", "PLA blanc", "Vis M4");
        assertThat(dashboard.ordersInProgress()).containsExactly(late, onTime);
        assertThat(dashboard.lateDeliveries()).containsExactly(late);
    }

    @Test
    void getDashboard_limitsCriticalProductsToTenButCountsThemAll() {
        List<ForecastResponse> forecasts = new ArrayList<>();
        IntStream.rangeClosed(1, 12).forEach(i -> forecasts.add(forecast("Produit " + i, ForecastStatus.TO_ORDER)));
        when(forecastService.findAll()).thenReturn(forecasts);
        when(purchaseOrderService.findAwaitingDelivery()).thenReturn(List.of());

        DashboardResponse dashboard = dashboardService.getDashboard(Role.MAGASINIER);

        assertThat(dashboard.counters().toOrder()).isEqualTo(12);
        assertThat(dashboard.criticalProducts()).hasSize(DashboardService.MAX_CRITICAL_PRODUCTS)
                .extracting(ForecastResponse::name).startsWith("Produit 1").endsWith("Produit 10");
        assertThat(dashboard.counters().outOfStock()).isZero();
        assertThat(dashboard.lateDeliveries()).isEmpty();
    }

    private static ForecastResponse forecast(String name, ForecastStatus status) {
        return new ForecastResponse(1L, "SKU", name, "pièce", 1, 1, "Fournisseur", 4, 0.5, 0.5, 2.0,
                TODAY.plusDays(2), status, false);
    }

    private static PurchaseOrderSummary order(Long id, LocalDate expectedDeliveryDate, boolean late) {
        Instant validatedAt = Instant.parse("2026-11-01T10:00:00Z");
        return new PurchaseOrderSummary(id, "BC-2026-000" + id, 1L, "ElectroComposants", PurchaseOrderStatus.VALIDATED,
                validatedAt, validatedAt, expectedDeliveryDate, late, 1, BigDecimal.TEN, null);
    }
}
