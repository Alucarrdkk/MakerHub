package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import be.makerhub.product.Product;
import be.makerhub.product.VatRate;
import be.makerhub.supplier.Supplier;

/**
 * TVA indicative du bon de commande : lignes regroupées par taux, TVA arrondie au cent une fois par taux,
 * TVA totale = somme des taux, TVAC = HTVA + TVA totale.
 */
class IndicativeVatTest {

    private static final Supplier SUPPLIER = OrderTestData.supplier(1L, "Atelier Fournitures", 6);

    /** Bon entièrement à 21 % : même résultat que l'ancien calcul (21 % du total, un seul arrondi). */
    @Test
    void of_withASingleRate_appliesItOnTheTotal() {
        PurchaseOrder order = OrderTestData.draft(1L, SUPPLIER);
        // 5 × 31,70 = 158,50
        order.addLine(product(1L, "31.70", VatRate.STANDARD), 5, null);

        IndicativeVat vat = IndicativeVat.of(order.getLines());

        // 158,50 × 0,21 = 33,285 → arrondi au cent le plus proche (demi vers le haut) : 33,29
        assertThat(vat.excludingVat()).isEqualByComparingTo("158.50");
        assertThat(vat.subtotals()).singleElement().satisfies(subtotal -> {
            assertThat(subtotal.rate()).isEqualTo(VatRate.STANDARD);
            assertThat(subtotal.base()).isEqualByComparingTo("158.50");
            assertThat(subtotal.vat()).isEqualByComparingTo("33.29");
        });
        assertThat(vat.vat()).isEqualByComparingTo("33.29");
        assertThat(vat.includingVat()).isEqualByComparingTo("191.79");
    }

    @Test
    void of_withMixedRates_summarizesEachRateFromTheHighest() {
        PurchaseOrder order = OrderTestData.draft(1L, SUPPLIER);
        // 6 % : 10 × 10,00 = 100,00 ; 21 % : 6 × 9,80 = 58,80 (ajoutée après, affichée avant)
        order.addLine(product(1L, "10.00", VatRate.REDUCED), 10, null);
        order.addLine(product(2L, "9.80", VatRate.STANDARD), 6, null);

        IndicativeVat vat = IndicativeVat.of(order.getLines());

        assertThat(vat.subtotals()).extracting(IndicativeVat.RateSubtotal::rate)
                .containsExactly(VatRate.STANDARD, VatRate.REDUCED);
        // 58,80 × 0,21 = 12,348 → 12,35 ; 100,00 × 0,06 = 6,00
        assertThat(vat.subtotals().get(0).base()).isEqualByComparingTo("58.80");
        assertThat(vat.subtotals().get(0).vat()).isEqualByComparingTo("12.35");
        assertThat(vat.subtotals().get(1).base()).isEqualByComparingTo("100.00");
        assertThat(vat.subtotals().get(1).vat()).isEqualByComparingTo("6.00");
        assertThat(vat.excludingVat()).isEqualByComparingTo("158.80");
        assertThat(vat.vat()).isEqualByComparingTo("18.35");
        assertThat(vat.includingVat()).isEqualByComparingTo("177.15");
    }

    /**
     * Un seul arrondi par taux, sur la base cumulée : deux lignes à 0,03 € donnent 0,06 × 21 % = 0,0126 → 0,01 €,
     * là où un arrondi par ligne aurait donné 0,01 + 0,01 = 0,02 €.
     */
    @Test
    void of_roundsOncePerRate_notPerLine() {
        PurchaseOrder order = OrderTestData.draft(1L, SUPPLIER);
        order.addLine(product(1L, "0.03", VatRate.STANDARD), 1, null);
        order.addLine(product(2L, "0.03", VatRate.STANDARD), 1, null);

        IndicativeVat vat = IndicativeVat.of(order.getLines());

        assertThat(vat.vat()).isEqualByComparingTo("0.01");
        assertThat(vat.includingVat()).isEqualByComparingTo("0.07");
    }

    /** La TVA totale est la somme des TVA par taux déjà arrondies : le TVAC correspond toujours au détail imprimé. */
    @Test
    void of_keepsIncludingVatEqualToTheSumOfThePrintedAmounts() {
        PurchaseOrder order = OrderTestData.draft(1L, SUPPLIER);
        // 12 % : 0,05 × 12 % = 0,006 → 0,01 ; 6 % : 0,25 × 6 % = 0,015 → 0,02 (demi vers le haut) ; 0 % : 0,00
        order.addLine(product(1L, "0.05", VatRate.INTERMEDIATE), 1, null);
        order.addLine(product(2L, "0.25", VatRate.REDUCED), 1, null);
        order.addLine(product(3L, "4.00", VatRate.ZERO), 1, null);

        IndicativeVat vat = IndicativeVat.of(order.getLines());

        assertThat(vat.subtotals()).extracting(IndicativeVat.RateSubtotal::vat)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("0.01"), new BigDecimal("0.02"),
                        new BigDecimal("0.00"));
        assertThat(vat.vat()).isEqualByComparingTo("0.03");
        assertThat(vat.includingVat()).isEqualByComparingTo(vat.excludingVat().add(vat.vat()));
        assertThat(vat.includingVat()).isEqualByComparingTo("4.33");
    }

    @Test
    void of_withoutLines_hasNoVat() {
        IndicativeVat vat = IndicativeVat.of(List.of());

        assertThat(vat.subtotals()).isEmpty();
        assertThat(vat.excludingVat()).isEqualByComparingTo("0");
        assertThat(vat.vat()).isEqualByComparingTo("0");
        assertThat(vat.includingVat()).isEqualByComparingTo("0");
    }

    /** Le taux de la ligne est figé à sa création, comme le prix : changer le taux du produit ne modifie pas le bon. */
    @Test
    void lineVatRate_staysTheOneOfItsCreation() {
        PurchaseOrder order = OrderTestData.draft(1L, SUPPLIER);
        Product product = product(1L, "10.00", VatRate.REDUCED);
        PurchaseOrderLine line = order.addLine(product, 10, null);

        product.setVatRate(VatRate.STANDARD);

        assertThat(line.getVatRate()).isEqualTo(VatRate.REDUCED);
        assertThat(IndicativeVat.of(order.getLines()).vat()).isEqualByComparingTo("6.00");
    }

    private static Product product(Long id, String unitPrice, VatRate vatRate) {
        Product product = OrderTestData.product(id, "Produit " + id, SUPPLIER, 0, 0, 1, unitPrice);
        product.setVatRate(vatRate);
        return product;
    }
}
