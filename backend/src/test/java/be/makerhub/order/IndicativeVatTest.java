package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

/** TVA indicative du bon de commande : 21 % du total HTVA, arrondie au cent, et TVAC = HTVA + TVA. */
class IndicativeVatTest {

    @Test
    void of_appliesTwentyOnePercentOnTheTotal() {
        IndicativeVat vat = IndicativeVat.of(new BigDecimal("158.50"));

        // 158,50 × 0,21 = 33,285 → arrondi au cent le plus proche (demi vers le haut) : 33,29
        assertThat(vat.vat()).isEqualByComparingTo("33.29");
        assertThat(vat.includingVat()).isEqualByComparingTo("191.79");
        assertThat(vat.excludingVat()).isEqualByComparingTo("158.50");
    }

    /** Un seul arrondi, sur le total : le TVAC est toujours exactement HTVA + TVA. */
    @Test
    void of_keepsIncludingVatEqualToTheSumOfItsParts() {
        IndicativeVat vat = IndicativeVat.of(new BigDecimal("0.03"));

        assertThat(vat.vat()).isEqualByComparingTo("0.01");
        assertThat(vat.includingVat()).isEqualByComparingTo(vat.excludingVat().add(vat.vat()));
    }

    @Test
    void of_withAnEmptyTotal_hasNoVat() {
        IndicativeVat vat = IndicativeVat.of(BigDecimal.ZERO.setScale(2));

        assertThat(vat.vat()).isEqualByComparingTo("0");
        assertThat(vat.includingVat()).isEqualByComparingTo("0");
    }
}
