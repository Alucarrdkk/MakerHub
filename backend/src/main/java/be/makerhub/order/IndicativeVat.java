package be.makerhub.order;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * TVA indicative imprimée sur le bon de commande : total HTVA, TVA et total TVAC.
 *
 * « Indicative » parce que c'est la facture du fournisseur qui fixe la TVA réellement due. Tout le reste de
 * l'application (prix en base, seuil d'approbation, totaux affichés) reste hors TVA : seul le PDF montre le TVAC.
 * Un seul taux, 21 % (taux normal belge), pour tous les produits : l'application ne connaît pas encore de taux
 * par produit (piste d'amélioration : taux réduit de 6 %, fournisseur d'un autre pays de l'UE sans TVA).
 *
 * @param excludingVat total HTVA, somme des lignes
 * @param vat          TVA calculée sur le total, arrondie au cent le plus proche
 * @param includingVat total TVAC = HTVA + TVA
 */
public record IndicativeVat(BigDecimal excludingVat, BigDecimal vat, BigDecimal includingVat) {

    /** Taux appliqué à toutes les lignes. */
    public static final BigDecimal RATE = new BigDecimal("0.21");

    /** Libellé du taux tel qu'il est imprimé : « 21 % ». */
    public static final String RATE_LABEL = "21 %";

    /**
     * Calcule la TVA sur le total HTVA (et non ligne par ligne) : une seule opération d'arrondi, donc
     * total TVAC = HTVA + TVA exactement, sans écart de centimes.
     */
    public static IndicativeVat of(BigDecimal excludingVat) {
        BigDecimal vat = excludingVat.multiply(RATE).setScale(2, RoundingMode.HALF_UP);
        return new IndicativeVat(excludingVat, vat, excludingVat.add(vat));
    }
}
