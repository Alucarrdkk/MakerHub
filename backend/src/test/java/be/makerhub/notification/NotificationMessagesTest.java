package be.makerhub.notification;

import static be.makerhub.notification.NotificationTestData.TODAY;
import static be.makerhub.notification.NotificationTestData.forecast;
import static be.makerhub.notification.NotificationTestData.order;
import static be.makerhub.notification.NotificationTestData.product;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import be.makerhub.forecast.ForecastStatus;

/**
 * Textes des notifications : format français des dates, guillemets, singulier / pluriel du délai.
 */
class NotificationMessagesTest {

    @Test
    void thresholdReached_mentionsStockUnitAndThreshold() {
        assertThat(NotificationMessages.thresholdReached(
                product(1L, "Filament PLA blanc 1,75 mm (1 kg)", "bobine", 5, 5, 4)))
                .isEqualTo("Seuil minimum atteint pour « Filament PLA blanc 1,75 mm (1 kg) » : stock 5 bobine (seuil 5).");
    }

    @Test
    void stockoutForecast_critical_mentionsFrenchDateAndLeadTime() {
        assertThat(NotificationMessages.stockoutForecast(forecast(
                product(1L, "Carte de développement ESP32", "pièce", 4, 10, 10),
                ForecastStatus.CRITICAL, TODAY.plusDays(8))))
                .isEqualTo("Rupture prévue le 18/11/2026 pour « Carte de développement ESP32 », avant la livraison "
                        + "la plus rapide possible (délai du fournisseur : 10 jours).");
    }

    @Test
    void stockoutForecast_outOfStock_saysOutOfStockWithSingularDay() {
        assertThat(NotificationMessages.stockoutForecast(forecast(
                product(1L, "Filament TPU flexible rouge", "bobine", 0, 2, 1), ForecastStatus.OUT_OF_STOCK, TODAY)))
                .isEqualTo("« Filament TPU flexible rouge » est en rupture de stock (délai du fournisseur : 1 jour).");
    }

    @Test
    void lateDelivery_mentionsReferenceSupplierAndExpectedDate() {
        assertThat(NotificationMessages.lateDelivery(order(7L, "BC-2026-0001", TODAY.minusDays(2), true)))
                .isEqualTo("Livraison en retard : le bon BC-2026-0001 de ElectroComposants était attendu le 08/11/2026.");
    }
}
