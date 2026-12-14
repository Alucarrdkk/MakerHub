package be.makerhub.notification;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import org.springframework.test.util.ReflectionTestUtils;

import be.makerhub.forecast.Forecast;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.Product;
import be.makerhub.product.VatRate;
import be.makerhub.supplier.Supplier;

/**
 * Données prêtes à l'emploi pour les tests unitaires des notifications.
 * Les id et le stock sont normalement fixés par la base : les tests les écrivent directement (ReflectionTestUtils).
 */
final class NotificationTestData {

    static final Instant NOW = Instant.parse("2026-11-10T10:00:00Z");
    static final LocalDate TODAY = LocalDate.parse("2026-11-10");

    private NotificationTestData() {
    }

    static Product product(Long id, String name, String unit, int stock, int minThreshold, int leadTimeDays) {
        Supplier supplier = new Supplier("Filaments Benelux", null, null, leadTimeDays);
        Product product = new Product("SKU-" + id, name, unit, minThreshold, 1, BigDecimal.ONE, VatRate.STANDARD, leadTimeDays, supplier);
        ReflectionTestUtils.setField(product, "id", id);
        ReflectionTestUtils.setField(product, "currentStock", stock);
        return product;
    }

    static ProductForecast forecast(Product product, ForecastStatus status, LocalDate estimatedStockoutDate) {
        return new ProductForecast(product, new Forecast(0.5, 0.5, null, estimatedStockoutDate, status, false));
    }

    static PurchaseOrderSummary order(Long id, String reference, LocalDate expectedDeliveryDate, boolean late) {
        return new PurchaseOrderSummary(id, reference, 1L, "ElectroComposants", PurchaseOrderStatus.VALIDATED,
                NOW, NOW, expectedDeliveryDate, late, 1, new BigDecimal("79.00"), null);
    }
}
