package be.makerhub.order;

import static be.makerhub.common.QuantityLimits.MAX_QUANTITY;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Quantité à proposer pour un produit : formule pure, sans Spring ni base de données
 * (même principe que ForecastCalculator), donc simple à tester et à expliquer.
 *
 * besoin = consommation moyenne/jour × (délai de livraison du produit + couverture) + seuil minimum
 *          − stock actuel − quantité déjà en commande
 * Si le besoin est nul ou négatif, rien à commander ; sinon il est arrondi au multiple SUPÉRIEUR
 * du conditionnement (on ne commande que des colis entiers), puis plafonné à la borne de saisie
 * d'une ligne de bon (QuantityLimits.MAX_QUANTITY).
 *
 * La couverture (jours de consommation que la commande doit tenir après sa livraison) est réglable par le
 * responsable (page Paramètres, /api/settings) : elle est reçue en paramètre.
 */
public final class OrderQuantityCalculator {

    /**
     * Décimales conservées avant l'arrondi au conditionnement. Les nombres à virgule de l'ordinateur ne
     * sont pas toujours exacts (62 ÷ 30 × 15 donne 31,000000000000004 au lieu de 31) : sans cette précaution,
     * un besoin de « 31 » avec un conditionnement de 31 deviendrait 62. Six décimales suffisent largement
     * pour des quantités d'atelier.
     */
    private static final int NEED_SCALE = 6;

    private OrderQuantityCalculator() {
    }

    /**
     * @param averageDailyConsumption consommation moyenne par jour, valeur EXACTE (non arrondie)
     * @param leadTimeDays            délai de livraison du produit, en jours
     * @param coverageDays            couverture visée après la livraison, en jours (paramètres de gestion)
     * @param minThreshold            seuil minimum du produit
     * @param currentStock            stock actuel
     * @param quantityOnOrder         quantité déjà commandée et pas encore livrée
     * @param packSize                conditionnement (au moins 1)
     */
    public static OrderQuantity calculate(double averageDailyConsumption, int leadTimeDays, int coverageDays,
                                          int minThreshold, int currentStock, long quantityOnOrder, int packSize) {
        double coverageNeed = averageDailyConsumption * (leadTimeDays + coverageDays);
        double need = coverageNeed + minThreshold - currentStock - quantityOnOrder;
        return new OrderQuantity(coverageDays, coverageNeed, need, roundUpToPackSize(need, packSize));
    }

    /**
     * Besoin débarrassé du bruit des nombres à virgule (voir NEED_SCALE). Sert à l'arrondi au conditionnement
     * ET à l'affichage dans la justification, pour que les deux s'appuient exactement sur la même valeur.
     */
    public static BigDecimal cleanNeed(double need) {
        return BigDecimal.valueOf(need).setScale(NEED_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * 7,2 avec un conditionnement de 5 → 10 ; un besoin nul ou négatif → 0 (rien à commander).
     * Le calcul reste en BigDecimal jusqu'au bout : avec une consommation ou un seuil démesuré, un calcul
     * en int déborderait (quantité négative ou erreur 500) et ferait échouer toutes les propositions.
     * Au-delà de MAX_QUANTITY, la proposition est ramenée au plus grand nombre de colis entiers qui reste
     * saisissable sur une ligne de bon : le brouillon reste modifiable par l'utilisateur.
     */
    private static int roundUpToPackSize(double need, int packSize) {
        BigDecimal cleanNeed = cleanNeed(need);
        if (cleanNeed.signum() <= 0) {
            return 0;
        }
        BigDecimal pack = BigDecimal.valueOf(packSize);
        BigDecimal quantity = cleanNeed.divide(pack, 0, RoundingMode.CEILING).multiply(pack);
        if (quantity.compareTo(BigDecimal.valueOf(MAX_QUANTITY)) > 0) {
            return largestPackMultipleWithinLimit(packSize);
        }
        return quantity.intValueExact();
    }

    /** Plus grand multiple du conditionnement ≤ MAX_QUANTITY (au moins un colis, même énorme). */
    private static int largestPackMultipleWithinLimit(int packSize) {
        return Math.max(MAX_QUANTITY / packSize, 1) * packSize;
    }
}
