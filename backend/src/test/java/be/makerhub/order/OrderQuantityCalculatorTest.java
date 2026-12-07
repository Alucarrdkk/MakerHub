package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/**
 * Tests unitaires de la formule de quantité proposée (aucune base, aucun Spring).
 * besoin = consommation × (délai + couverture) + seuil − stock − déjà en commande, arrondi au conditionnement supérieur.
 * Sauf mention contraire, couverture d'origine des paramètres de gestion : 14 jours.
 */
class OrderQuantityCalculatorTest {

    private static final int COVERAGE_DAYS = 14;

    // ---------- Pas de besoin ----------

    @Test
    void negativeNeed_proposesNothing() {
        // Sans consommation : 0 + seuil 5 − stock 10 = −5
        OrderQuantity result = OrderQuantityCalculator.calculate(0, 4, COVERAGE_DAYS, 5, 10, 0, 5);

        assertThat(result.need()).isEqualTo(-5.0);
        assertThat(result.quantity()).isZero();
        assertThat(result.isNeeded()).isFalse();
    }

    @Test
    void zeroNeed_proposesNothing() {
        // Stock pile au seuil, sans consommation : rien à commander
        OrderQuantity result = OrderQuantityCalculator.calculate(0, 4, COVERAGE_DAYS, 5, 5, 0, 5);

        assertThat(result.need()).isZero();
        assertThat(result.isNeeded()).isFalse();
    }

    // ---------- Arrondi au conditionnement ----------

    @Test
    void needAlreadyMultipleOfPackSize_isKeptAsIs() {
        // 0 + seuil 10 − stock 0 = 10, conditionnement 5 : déjà 2 colis entiers
        assertThat(OrderQuantityCalculator.calculate(0, 4, COVERAGE_DAYS, 10, 0, 0, 5).quantity()).isEqualTo(10);
    }

    @Test
    void needJustAboveMultiple_isRoundedUpToNextPack() {
        // Besoin 11 avec un conditionnement de 5 : il faut un troisième colis
        assertThat(OrderQuantityCalculator.calculate(0, 4, COVERAGE_DAYS, 11, 0, 0, 5).quantity()).isEqualTo(15);
    }

    @Test
    void packSizeOfOne_roundsUpToWholeUnit() {
        // 14/30 × (10 + 14) = 11,2 ; + 10 − 4 − 10 = 7,2 → 8 unités
        assertThat(OrderQuantityCalculator.calculate(14.0 / 30, 10, COVERAGE_DAYS, 10, 4, 10, 1).quantity()).isEqualTo(8);
    }

    // ---------- Valeurs exactes et « déjà en commande » ----------

    @Test
    void exampleFromBusinessRules_usesExactConsumption() {
        // Consommation exacte 0,4666... (et non 0,47 arrondi) × 24 jours = 11,2
        OrderQuantity result = OrderQuantityCalculator.calculate(14.0 / 30, 10, COVERAGE_DAYS, 10, 4, 10, 5);

        assertThat(result.coverageNeed()).isCloseTo(11.2, within(1e-9));
        assertThat(result.need()).isCloseTo(7.2, within(1e-9));
        assertThat(result.quantity()).isEqualTo(10);
    }

    @Test
    void quantityOnOrder_isDeductedFromNeed() {
        // Même produit sans commande en cours : besoin 17,2 → 20 au lieu de 10
        assertThat(OrderQuantityCalculator.calculate(14.0 / 30, 10, COVERAGE_DAYS, 10, 4, 0, 5).quantity()).isEqualTo(20);
    }

    @Test
    void quantityOnOrderCoveringTheNeed_proposesNothing() {
        // Besoin 17,2 avant commande en cours ; 20 déjà commandés suffisent
        assertThat(OrderQuantityCalculator.calculate(14.0 / 30, 10, COVERAGE_DAYS, 10, 4, 20, 5).isNeeded()).isFalse();
    }

    @Test
    void floatingPointNoise_doesNotAddAnExtraPack() {
        // 62/30 × 15 vaut 31,000000000000004 en virgule flottante : le besoin réel est 31, soit 1 colis de 31
        OrderQuantity result = OrderQuantityCalculator.calculate(62.0 / 30, 1, COVERAGE_DAYS, 0, 0, 0, 31);

        assertThat(result.coverageNeed()).isGreaterThan(31.0);
        assertThat(result.quantity()).isEqualTo(31);
    }

    // ---------- Valeurs démesurées : jamais de débordement ----------

    @Test
    void hugeNeed_isCappedToLargestWholePackWithinLimit() {
        // Seuil d'un million et conditionnement de 300 000 : 4 colis (1 200 000) dépasseraient la borne,
        // la proposition est ramenée à 3 colis (900 000)
        OrderQuantity result = OrderQuantityCalculator.calculate(0, 4, COVERAGE_DAYS, 1_000_000, 0, 0, 300_000);

        assertThat(result.quantity()).isEqualTo(900_000);
    }

    @Test
    void needBeyondIntRange_doesNotOverflowNorThrow() {
        // Besoin d'environ 3 milliards (au-delà d'un int) : ni erreur ni quantité négative
        OrderQuantity result = OrderQuantityCalculator.calculate(100_000_000, 16, COVERAGE_DAYS, 0, 0, 0, 7);

        assertThat(result.quantity()).isPositive().isLessThanOrEqualTo(1_000_000);
        assertThat(result.quantity() % 7).isZero();
    }

    @Test
    void packSizeAtLimit_proposesOnePack() {
        assertThat(OrderQuantityCalculator.calculate(0, 4, COVERAGE_DAYS, 10, 0, 0, 1_000_000).quantity()).isEqualTo(1_000_000);
    }

    @Test
    void coverage_isLeadTimePlusCoverageDays() {
        // 2 par jour × (3 + 14) = 34
        assertThat(OrderQuantityCalculator.calculate(2, 3, COVERAGE_DAYS, 0, 0, 0, 1).coverageNeed()).isEqualTo(34.0);
    }

    /** La couverture est un paramètre : 30 jours au lieu de 14 → 2 × (3 + 30) = 66, et elle est rendue avec le résultat. */
    @Test
    void coverage_usesTheCoverageDaysReceived() {
        OrderQuantity result = OrderQuantityCalculator.calculate(2, 3, 30, 0, 0, 0, 1);

        assertThat(result.coverageNeed()).isEqualTo(66.0);
        assertThat(result.quantity()).isEqualTo(66);
        assertThat(result.coverageDays()).isEqualTo(30);
    }
}
