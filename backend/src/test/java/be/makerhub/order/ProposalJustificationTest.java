package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import be.makerhub.forecast.Forecast;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.product.Product;
import be.makerhub.product.VatRate;
import be.makerhub.supplier.Supplier;

/**
 * Tests unitaires du texte de justification d'une ligne proposée (format français des nombres).
 */
class ProposalJustificationTest {

    // Couverture d'origine des paramètres de gestion
    private static final int COVERAGE_DAYS = 14;
    // Délai de livraison de 10 jours
    private static final Supplier SUPPLIER = new Supplier("ElectroComposants", null, null, 10);

    @Test
    void build_detailsEveryStepOfTheCalculationInFrench() {
        Product product = product(4, 10, 5);
        Forecast forecast = forecast(14.0 / 30, 4.0 / 7, false);
        OrderQuantity result = OrderQuantityCalculator.calculate(14.0 / 30, 10, COVERAGE_DAYS, 10, 4, 10, 5);

        String justification = ProposalJustification.build(product, forecast, 10, result);

        assertThat(justification).isEqualTo("Consommation moyenne 0,47/jour × (délai 10 j + couverture 14 j) = 11,2"
                + " ; + seuil minimum 10 ; − stock 4 ; − déjà en commande 10 ; besoin 7,2 → 10 (conditionnement de 5).");
    }

    /** La justification cite la couverture réellement utilisée par le calcul, pas une valeur écrite en dur. */
    @Test
    void build_citesTheCoverageUsedByTheCalculation() {
        Product product = product(0, 0, 1);
        Forecast forecast = forecast(1.0, 1.0, false);
        OrderQuantity result = OrderQuantityCalculator.calculate(1.0, 10, 30, 0, 0, 0, 1);

        assertThat(ProposalJustification.build(product, forecast, 0, result))
                .startsWith("Consommation moyenne 1/jour × (délai 10 j + couverture 30 j) = 40 ;")
                .contains("besoin 40 → 40 (conditionnement de 1).");
    }

    @Test
    void build_withUnusualConsumption_addsAWarning() {
        Product product = product(0, 20, 100);
        // Moyenne 1/jour, récente 2/jour : hausse signalée
        Forecast forecast = forecast(1.0, 2.0, true);
        OrderQuantity result = OrderQuantityCalculator.calculate(1.0, 10, COVERAGE_DAYS, 20, 0, 0, 100);

        String justification = ProposalJustification.build(product, forecast, 0, result);

        assertThat(justification)
                .startsWith("Consommation moyenne 1/jour × (délai 10 j + couverture 14 j) = 24 ;")
                .contains("besoin 44 → 100 (conditionnement de 100).")
                .endsWith("Attention : consommation en hausse, 2/jour sur les 7 derniers jours contre 1/jour "
                        + "en moyenne sur 30 jours : la quantité peut être augmentée.");
    }

    @Test
    void build_tinyPositiveNeed_isNeverDisplayedAsZero() {
        Product product = product(0, 0, 5);
        // 0,001 × 24 jours = 0,024 : besoin positif mais inférieur à 0,05
        Forecast forecast = forecast(0.001, 0, false);
        OrderQuantity result = OrderQuantityCalculator.calculate(0.001, 10, COVERAGE_DAYS, 0, 0, 0, 5);

        assertThat(ProposalJustification.build(product, forecast, 0, result))
                .contains("besoin 0,1 → 5 (conditionnement de 5).");
    }

    @Test
    void build_fitsInTheDatabaseColumn() {
        Product product = product(123_456, 999_999, 1_000);
        Forecast forecast = forecast(12_345.678, 98_765.432, true);
        OrderQuantity result = OrderQuantityCalculator.calculate(12_345.678, 10, COVERAGE_DAYS, 999_999, 123_456, 999_999, 1_000);

        // Colonne justification VARCHAR(500), même avec de grands nombres
        assertThat(ProposalJustification.build(product, forecast, 999_999, result)).hasSizeLessThan(500);
    }

    private static Forecast forecast(double average, double recent, boolean unusual) {
        return new Forecast(average, recent, null, null, ForecastStatus.TO_ORDER, unusual);
    }

    private static Product product(int stock, int minThreshold, int packSize) {
        Product product = new Product("ELE-ESP32", "ESP32", "pièce", minThreshold, packSize, BigDecimal.ONE, VatRate.STANDARD, SUPPLIER.getLeadTimeDays(), SUPPLIER);
        ReflectionTestUtils.setField(product, "currentStock", stock);
        return product;
    }
}
