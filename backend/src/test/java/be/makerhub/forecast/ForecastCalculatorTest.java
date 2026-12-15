package be.makerhub.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

/**
 * Tests unitaires des formules de prévision (aucune base, aucun Spring : de simples appels de méthode).
 *
 * Repères utilisés dans les tests de statut : délai de livraison de 4 jours et règles d'origine (marge de 7 jours,
 * coefficient 1,5), donc fenêtre de commande = 4 + 7 (marge) = 11 jours. Une consommation de 300 sorties sur 30 jours donne 10 par jour,
 * si bien qu'un stock de 39 correspond à 3,9 jours avant rupture, 40 à 4,0 jours, etc.
 */
class ForecastCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    private static final int LEAD_TIME_DAYS = 4;
    // 300 sorties sur 30 jours = 10 par jour
    private static final long TEN_PER_DAY = 300;
    // Seuil bas : dans les tests de délai, le stock reste toujours au-dessus du seuil
    private static final int LOW_THRESHOLD = 1;
    // Paramètres de gestion d'origine : marge de 7 jours, coefficient de consommation inhabituelle 1,5
    private static final ForecastRules DEFAULT_RULES = new ForecastRules(7, 1.5);

    // ---------- Consommations ----------

    @Test
    void averageConsumption_isOutflowsOf30DaysDividedBy30() {
        Forecast forecast = calculate(100, 5, 15, 0);

        assertThat(forecast.averageDailyConsumption()).isEqualTo(0.5);
    }

    @Test
    void recentConsumption_isOutflowsOf7DaysDividedBy7() {
        Forecast forecast = calculate(100, 5, 30, 14);

        assertThat(forecast.recentDailyConsumption()).isEqualTo(2.0);
    }

    // ---------- Jours et date de rupture ----------

    @Test
    void daysUntilStockout_isStockDividedByAverageConsumption() {
        // 60 sorties sur 30 jours = 2 par jour ; 20 en stock = 10 jours
        Forecast forecast = calculate(20, 5, 60, 0);

        assertThat(forecast.daysUntilStockout()).isEqualTo(10.0);
        assertThat(forecast.estimatedStockoutDate()).isEqualTo(TODAY.plusDays(10));
    }

    @Test
    void estimatedStockoutDate_usesWholeDaysRoundedDown() {
        // 13 ÷ 2 = 6,5 jours : la rupture est attendue dans 6 jours (partie entière)
        Forecast forecast = calculate(13, 5, 60, 0);

        assertThat(forecast.daysUntilStockout()).isEqualTo(6.5);
        assertThat(forecast.estimatedStockoutDate()).isEqualTo(TODAY.plusDays(6));
    }

    @Test
    void daysUntilStockout_keepsExactValueWithoutRounding() {
        // 10 ÷ (14/30) = 21,428... : l'arrondi est réservé à l'affichage
        Forecast forecast = calculate(10, 5, 14, 0);

        assertThat(forecast.daysUntilStockout()).isCloseTo(21.4285714, within(1e-6));
        assertThat(forecast.estimatedStockoutDate()).isEqualTo(TODAY.plusDays(21));
    }

    @Test
    void zeroConsumption_daysAndDateAreUndefined() {
        Forecast forecast = calculate(10, 5, 0, 0);

        assertThat(forecast.averageDailyConsumption()).isZero();
        assertThat(forecast.recentDailyConsumption()).isZero();
        assertThat(forecast.daysUntilStockout()).isNull();
        assertThat(forecast.estimatedStockoutDate()).isNull();
    }

    @Test
    void zeroStock_meansZeroDaysAndStockoutToday() {
        Forecast forecast = calculate(0, 5, 60, 14);

        assertThat(forecast.daysUntilStockout()).isZero();
        assertThat(forecast.estimatedStockoutDate()).isEqualTo(TODAY);
    }

    @Test
    void zeroStockWithoutConsumption_stillMeansZeroDaysAndStockoutToday() {
        Forecast forecast = calculate(0, 5, 0, 0);

        assertThat(forecast.daysUntilStockout()).isZero();
        assertThat(forecast.estimatedStockoutDate()).isEqualTo(TODAY);
    }

    // ---------- Statut OUT_OF_STOCK ----------

    @Test
    void status_zeroStock_isOutOfStock() {
        // Prioritaire sur CRITICAL : 0 jour est aussi inférieur au délai
        assertThat(calculate(0, 5, 60, 14).status()).isEqualTo(ForecastStatus.OUT_OF_STOCK);
    }

    @Test
    void status_zeroStockWithoutConsumption_isOutOfStock() {
        assertThat(calculate(0, 5, 0, 0).status()).isEqualTo(ForecastStatus.OUT_OF_STOCK);
    }

    // ---------- Frontière CRITICAL / TO_ORDER : délai de livraison (4 jours) ----------

    @Test
    void status_stockoutJustBeforeLeadTime_isCritical() {
        // 3,9 jours < 4 jours de délai
        assertThat(calculate(39, LOW_THRESHOLD, TEN_PER_DAY, 0).status()).isEqualTo(ForecastStatus.CRITICAL);
    }

    @Test
    void status_stockoutExactlyAtLeadTime_isToOrder() {
        // 4,0 jours : la livraison arrive pile le jour de la rupture, ce n'est pas encore critique
        assertThat(calculate(40, LOW_THRESHOLD, TEN_PER_DAY, 0).status()).isEqualTo(ForecastStatus.TO_ORDER);
    }

    @Test
    void status_stockoutJustAfterLeadTime_isToOrder() {
        assertThat(calculate(41, LOW_THRESHOLD, TEN_PER_DAY, 0).status()).isEqualTo(ForecastStatus.TO_ORDER);
    }

    @Test
    void status_criticalTakesPrecedenceOverThreshold() {
        // Stock sous le seuil ET rupture avant le délai : le cas le plus grave l'emporte
        assertThat(calculate(39, 50, TEN_PER_DAY, 0).status()).isEqualTo(ForecastStatus.CRITICAL);
    }

    // ---------- Frontière TO_ORDER / OK : délai + marge (4 + 7 = 11 jours) ----------

    @Test
    void status_stockoutJustBeforeLeadTimePlusMargin_isToOrder() {
        assertThat(calculate(109, LOW_THRESHOLD, TEN_PER_DAY, 0).status()).isEqualTo(ForecastStatus.TO_ORDER);
    }

    @Test
    void status_stockoutExactlyAtLeadTimePlusMargin_isToOrder() {
        assertThat(calculate(110, LOW_THRESHOLD, TEN_PER_DAY, 0).status()).isEqualTo(ForecastStatus.TO_ORDER);
    }

    @Test
    void status_stockoutJustAfterLeadTimePlusMargin_isOk() {
        assertThat(calculate(111, LOW_THRESHOLD, TEN_PER_DAY, 0).status()).isEqualTo(ForecastStatus.OK);
    }

    // ---------- Frontière TO_ORDER / OK : seuil minimum (5), sans consommation ----------

    @Test
    void status_stockBelowThreshold_isToOrder() {
        assertThat(calculate(4, 5, 0, 0).status()).isEqualTo(ForecastStatus.TO_ORDER);
    }

    @Test
    void status_stockAtThreshold_isToOrder() {
        assertThat(calculate(5, 5, 0, 0).status()).isEqualTo(ForecastStatus.TO_ORDER);
    }

    @Test
    void status_stockJustAboveThresholdWithoutConsumption_isOk() {
        assertThat(calculate(6, 5, 0, 0).status()).isEqualTo(ForecastStatus.OK);
    }

    @Test
    void status_stockAtThresholdWithDistantStockout_isToOrder() {
        // Rupture lointaine (500 jours) mais seuil atteint : il faut quand même commander
        assertThat(calculate(500, 500, 30, 0).status()).isEqualTo(ForecastStatus.TO_ORDER);
    }

    // ---------- Situation inhabituelle : récente > 1,5 × moyenne (moyenne de 2 par jour) ----------

    @Test
    void unusualConsumption_ratioJustBelow1Point5_isFalse() {
        // 20 ÷ 7 = 2,86 par jour < 3 (= 1,5 × 2)
        assertThat(calculate(100, 5, 60, 20).unusualConsumption()).isFalse();
    }

    @Test
    void unusualConsumption_ratioExactly1Point5_isFalse() {
        // 21 ÷ 7 = 3 par jour, exactement 1,5 × 2 : il faut le DÉPASSER
        assertThat(calculate(100, 5, 60, 21).unusualConsumption()).isFalse();
    }

    @Test
    void unusualConsumption_ratioAbove1Point5_isTrue() {
        // 22 ÷ 7 = 3,14 par jour > 3
        assertThat(calculate(100, 5, 60, 22).unusualConsumption()).isTrue();
    }

    @Test
    void unusualConsumption_zeroAverageConsumption_isFalse() {
        assertThat(calculate(100, 5, 0, 0).unusualConsumption()).isFalse();
    }

    // ---------- Règles réglables (paramètres de gestion) ----------

    /** 12 jours avant rupture : au-delà de 4 + 7, mais dans 4 + 10 quand la marge passe à 10 jours. */
    @Test
    void status_usesTheOrderMarginReceived() {
        assertThat(calculate(120, LOW_THRESHOLD, TEN_PER_DAY, 0).status()).isEqualTo(ForecastStatus.OK);

        Forecast widerMargin = ForecastCalculator.calculate(120, LOW_THRESHOLD, LEAD_TIME_DAYS, TEN_PER_DAY, 0, TODAY,
                new ForecastRules(10, 1.5));

        assertThat(widerMargin.status()).isEqualTo(ForecastStatus.TO_ORDER);
    }

    /** 3,14 par jour contre 2 en moyenne (× 1,57) : inhabituel à 1,5, normal quand le coefficient passe à 2. */
    @Test
    void unusualConsumption_usesTheRatioReceived() {
        assertThat(calculate(100, 5, 60, 22).unusualConsumption()).isTrue();

        Forecast higherRatio = ForecastCalculator.calculate(100, 5, LEAD_TIME_DAYS, 60, 22, TODAY,
                new ForecastRules(7, 2.0));

        assertThat(higherRatio.unusualConsumption()).isFalse();
    }

    /** Raccourci : délai de 4 jours, date du jour fixe et règles d'origine ; seuls les paramètres qui varient sont passés. */
    private static Forecast calculate(int stock, int threshold, long outLast30Days, long outLast7Days) {
        return ForecastCalculator.calculate(stock, threshold, LEAD_TIME_DAYS, outLast30Days, outLast7Days, TODAY,
                DEFAULT_RULES);
    }
}
