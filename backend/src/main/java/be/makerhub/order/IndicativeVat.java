package be.makerhub.order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import be.makerhub.product.VatRate;

/**
 * TVA indicative imprimée sur le bon de commande : total HTVA, TVA par taux, TVA totale et total TVAC.
 *
 * « Indicative » parce que c'est la facture du fournisseur qui fixe la TVA réellement due. Tout le reste de
 * l'application (prix en base, seuil d'approbation, totaux affichés à l'écran) reste hors TVA : seul le PDF
 * montre la TVA et le TVAC.
 *
 * Chaque ligne porte son propre taux, figé à sa création (PurchaseOrderLine). Le calcul suit le récapitulatif
 * d'une facture : les lignes sont regroupées par taux, et la TVA est calculée sur la base de chaque taux (et non
 * ligne par ligne) avec un seul arrondi par taux. Pour un bon entièrement à 21 %, le résultat est donc le même
 * que l'ancien calcul sur le total.
 *
 * @param excludingVat total HTVA, somme des lignes
 * @param subtotals    récapitulatif par taux présent dans le bon, du plus élevé au plus bas
 * @param vat          TVA totale, somme des TVA par taux
 * @param includingVat total TVAC = HTVA + TVA totale
 */
public record IndicativeVat(BigDecimal excludingVat, List<RateSubtotal> subtotals, BigDecimal vat,
                            BigDecimal includingVat) {

    /** Ordre d'affichage : taux décroissant (21 %, puis 12 %, 6 %, 0 %). */
    private static final Comparator<RateSubtotal> BY_RATE_DESCENDING =
            Comparator.comparingInt((RateSubtotal subtotal) -> subtotal.rate().percent()).reversed();

    /**
     * Part du bon soumise à un taux donné.
     *
     * @param rate taux de TVA
     * @param base total HTVA des lignes à ce taux
     * @param vat  base × taux, arrondie au cent le plus proche (demi vers le haut)
     */
    public record RateSubtotal(VatRate rate, BigDecimal base, BigDecimal vat) {
    }

    /** Calcule le récapitulatif à partir des lignes du bon (taux et totaux de ligne figés). */
    public static IndicativeVat of(Collection<PurchaseOrderLine> lines) {
        // EnumMap : regroupement simple, une entrée par taux présent
        Map<VatRate, BigDecimal> basesByRate = new EnumMap<>(VatRate.class);
        for (PurchaseOrderLine line : lines) {
            basesByRate.merge(line.getVatRate(), line.getLineTotal(), BigDecimal::add);
        }
        List<RateSubtotal> subtotals = basesByRate.entrySet().stream()
                .map(entry -> subtotal(entry.getKey(), entry.getValue()))
                .sorted(BY_RATE_DESCENDING)
                .toList();
        BigDecimal excludingVat = sum(subtotals.stream().map(RateSubtotal::base).toList());
        BigDecimal vat = sum(subtotals.stream().map(RateSubtotal::vat).toList());
        return new IndicativeVat(excludingVat, subtotals, vat, excludingVat.add(vat));
    }

    /** Un seul arrondi par taux : le TVAC est toujours exactement HTVA + somme des TVA affichées. */
    private static RateSubtotal subtotal(VatRate rate, BigDecimal base) {
        BigDecimal roundedBase = base.setScale(2, RoundingMode.HALF_UP);
        BigDecimal vat = roundedBase.multiply(rate.rate()).setScale(2, RoundingMode.HALF_UP);
        return new RateSubtotal(rate, roundedBase, vat);
    }

    /** Somme à 2 décimales ; 0,00 pour un bon sans ligne. */
    private static BigDecimal sum(List<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }
}
