package be.makerhub.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

/**
 * Mise en forme française, en particulier les quantités avec leur unité accordée que le modèle recopie
 * dans le rapport hebdomadaire (il n'accordait pas les unités lui-même).
 */
class FrenchFormatTest {

    /** Espace insécable placée entre les milliers (voir FrenchFormat). */
    private static final String NBSP = " ";

    @Test
    void quantity_isPluralOnlyAboveOne() {
        assertThat(FrenchFormat.quantity(100, "pièce")).isEqualTo("100 pièces");
        assertThat(FrenchFormat.quantity(6, "litre")).isEqualTo("6 litres");
        assertThat(FrenchFormat.quantity(8, "bobine")).isEqualTo("8 bobines");
        assertThat(FrenchFormat.quantity(1.5, "flacon")).isEqualTo("1,5 flacons");
        assertThat(FrenchFormat.quantity(1, "pièce")).isEqualTo("1 pièce");
        assertThat(FrenchFormat.quantity(1, "boîte")).isEqualTo("1 boîte");
        // En français, zéro et les quantités inférieures à 1 restent au singulier
        assertThat(FrenchFormat.quantity(0, "pièce")).isEqualTo("0 pièce");
        assertThat(FrenchFormat.quantity(0.47, "pièce")).isEqualTo("0,47 pièce");
    }

    @Test
    void quantity_leavesSymbolsAndWordsEndingInSXZUnchanged() {
        assertThat(FrenchFormat.quantity(2.5, "kg")).isEqualTo("2,5 kg");
        assertThat(FrenchFormat.quantity(12, "m")).isEqualTo("12 m");
        assertThat(FrenchFormat.quantity(3, "L")).isEqualTo("3 L");
        assertThat(FrenchFormat.quantity(40, "mm")).isEqualTo("40 mm");
        assertThat(FrenchFormat.quantity(3, "colis")).isEqualTo("3 colis");
        assertThat(FrenchFormat.quantity(2, "prix")).isEqualTo("2 prix");
        assertThat(FrenchFormat.quantity(2, "gaz")).isEqualTo("2 gaz");
    }

    @Test
    void quantity_handlesAuEndingsAndMultiWordUnits() {
        assertThat(FrenchFormat.quantity(2, "rouleau")).isEqualTo("2 rouleaux");
        assertThat(FrenchFormat.quantity(3, "tuyau")).isEqualTo("3 tuyaux");
        // Seul le premier mot s'accorde
        assertThat(FrenchFormat.quantity(2, "boîte de 100")).isEqualTo("2 boîtes de 100");
    }

    @Test
    void quantity_formatsNumbersTheFrenchWay() {
        assertThat(FrenchFormat.quantity(1234, "pièce")).isEqualTo("1" + NBSP + "234 pièces");
        assertThat(FrenchFormat.quantity(2.456, "litre")).isEqualTo("2,46 litres");
    }

    @Test
    void amount_alwaysHasTwoDecimalsAndTheEuroSign() {
        assertThat(FrenchFormat.amount(new BigDecimal("42"))).isEqualTo("42,00" + NBSP + "€");
    }
}
