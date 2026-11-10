package be.makerhub.order;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Quantité à proposer pour un produit : formule pure, sans Spring ni base de données
 * (même principe que ForecastCalculator), donc simple à tester et à expliquer.
 *
 * besoin = consommation moyenne/jour × (délai fournisseur + couverture) + seuil minimum
 *          − stock actuel − quantité déjà en commande
 * Si le besoin est nul ou négatif, rien à commander ; sinon il est arrondi au multiple SUPÉRIEUR
 * du conditionnement (on ne commande que des colis entiers).
 */
public final class OrderQuantityCalculator {

    /**
     * Couverture visée après la livraison : la commande doit tenir deux semaines au rythme actuel,
     * ce qui évite de recommander chaque semaine les mêmes produits.
     */
    public static final int COVERAGE_DAYS = 14;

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
     * @param leadTimeDays            délai de livraison du fournisseur, en jours
     * @param minThreshold            seuil minimum du produit
     * @param currentStock            stock actuel
     * @param quantityOnOrder         quantité déjà commandée et pas encore livrée
     * @param packSize                conditionnement (au moins 1)
     */
    public static OrderQuantity calculate(double averageDailyConsumption, int leadTimeDays, int minThreshold,
                                          int currentStock, long quantityOnOrder, int packSize) {
        double coverageNeed = averageDailyConsumption * (leadTimeDays + COVERAGE_DAYS);
        double need = coverageNeed + minThreshold - currentStock - quantityOnOrder;
        return new OrderQuantity(coverageNeed, need, roundUpToPackSize(need, packSize));
    }

    /**
     * Besoin débarrassé du bruit des nombres à virgule (voir NEED_SCALE). Sert à l'arrondi au conditionnement
     * ET à l'affichage dans la justification, pour que les deux s'appuient exactement sur la même valeur.
     */
    public static BigDecimal cleanNeed(double need) {
        return BigDecimal.valueOf(need).setScale(NEED_SCALE, RoundingMode.HALF_UP);
    }

    /** 7,2 avec un conditionnement de 5 → 10 ; un besoin nul ou négatif → 0 (rien à commander). */
    private static int roundUpToPackSize(double need, int packSize) {
        BigDecimal cleanNeed = cleanNeed(need);
        if (cleanNeed.signum() <= 0) {
            return 0;
        }
        BigDecimal pack = BigDecimal.valueOf(packSize);
        int packs = cleanNeed.divide(pack, 0, RoundingMode.CEILING).intValueExact();
        return packs * packSize;
    }
}
