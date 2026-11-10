package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/**
 * Tests unitaires de la formule de quantité proposée (aucune base, aucun Spring).
 * besoin = consommation × (délai + 14) + seuil − stock − déjà en commande, arrondi au conditionnement supérieur.
 */
class OrderQuantityCalculatorTest {

    // ---------- Pas de besoin ----------

    @Test
    void negativeNeed_proposesNothing() {
        // Sans consommation : 0 + seuil 5 − stock 10 = −5
        OrderQuantity result = OrderQuantityCalculator.calculate(0, 4, 5, 10, 0, 5);

        assertThat(result.need()).isEqualTo(-5.0);
        assertThat(result.quantity()).isZero();
        assertThat(result.isNeeded()).isFalse();
    }

    @Test
    void zeroNeed_proposesNothing() {
        // Stock pile au seuil, sans consommation : rien à commander
        OrderQuantity result = OrderQuantityCalculator.calculate(0, 4, 5, 5, 0, 5);

        assertThat(result.need()).isZero();
        assertThat(result.isNeeded()).isFalse();
    }

    // ---------- Arrondi au conditionnement ----------

    @Test
    void needAlreadyMultipleOfPackSize_isKeptAsIs() {
        // 0 + seuil 10 − stock 0 = 10, conditionnement 5 : déjà 2 colis entiers
        assertThat(OrderQuantityCalculator.calculate(0, 4, 10, 0, 0, 5).quantity()).isEqualTo(10);
    }

    @Test
    void needJustAboveMultiple_isRoundedUpToNextPack() {
        // Besoin 11 avec un conditionnement de 5 : il faut un troisième colis
        assertThat(OrderQuantityCalculator.calculate(0, 4, 11, 0, 0, 5).quantity()).isEqualTo(15);
    }

    @Test
    void packSizeOfOne_roundsUpToWholeUnit() {
        // 14/30 × (10 + 14) = 11,2 ; + 10 − 4 − 10 = 7,2 → 8 unités
        assertThat(OrderQuantityCalculator.calculate(14.0 / 30, 10, 10, 4, 10, 1).quantity()).isEqualTo(8);
    }

    // ---------- Valeurs exactes et « déjà en commande » ----------

    @Test
    void exampleFromBusinessRules_usesExactConsumption() {
        // Consommation exacte 0,4666... (et non 0,47 arrondi) × 24 jours = 11,2
        OrderQuantity result = OrderQuantityCalculator.calculate(14.0 / 30, 10, 10, 4, 10, 5);

        assertThat(result.coverageNeed()).isCloseTo(11.2, within(1e-9));
        assertThat(result.need()).isCloseTo(7.2, within(1e-9));
        assertThat(result.quantity()).isEqualTo(10);
    }

    @Test
    void quantityOnOrder_isDeductedFromNeed() {
        // Même produit sans commande en cours : besoin 17,2 → 20 au lieu de 10
        assertThat(OrderQuantityCalculator.calculate(14.0 / 30, 10, 10, 4, 0, 5).quantity()).isEqualTo(20);
    }

    @Test
    void quantityOnOrderCoveringTheNeed_proposesNothing() {
        // Besoin 17,2 avant commande en cours ; 20 déjà commandés suffisent
        assertThat(OrderQuantityCalculator.calculate(14.0 / 30, 10, 10, 4, 20, 5).isNeeded()).isFalse();
    }

    @Test
    void floatingPointNoise_doesNotAddAnExtraPack() {
        // 62/30 × 15 vaut 31,000000000000004 en virgule flottante : le besoin réel est 31, soit 1 colis de 31
        OrderQuantity result = OrderQuantityCalculator.calculate(62.0 / 30, 1, 0, 0, 0, 31);

        assertThat(result.coverageNeed()).isGreaterThan(31.0);
        assertThat(result.quantity()).isEqualTo(31);
    }

    @Test
    void coverage_isLeadTimePlusFourteenDays() {
        // 2 par jour × (3 + 14) = 34
        assertThat(OrderQuantityCalculator.calculate(2, 3, 0, 0, 0, 1).coverageNeed()).isEqualTo(34.0);
        assertThat(OrderQuantityCalculator.COVERAGE_DAYS).isEqualTo(14);
    }
}
