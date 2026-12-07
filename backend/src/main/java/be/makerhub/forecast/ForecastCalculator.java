package be.makerhub.forecast;

import java.time.LocalDate;

/**
 * Cœur de la prévision des ruptures : formules pures, sans Spring ni base de données.
 * Elle reçoit des nombres déjà connus (stock, seuil, délai, totaux de sorties, date du jour) et renvoie
 * le résultat : facile à tester et à expliquer, car le même appel donne toujours le même résultat.
 *
 * Les fenêtres de consommation (30 et 7 jours, fixées par le cahier des charges) sont des constantes regroupées
 * ici ; la marge de commande et le coefficient de consommation inhabituelle sont réglables par le responsable
 * (paramètres de gestion) et arrivent dans ForecastRules.
 */
public final class ForecastCalculator {

    /** Fenêtre de la consommation moyenne : les 30 derniers jours lissent les variations ponctuelles. */
    public static final int CONSUMPTION_WINDOW_DAYS = 30;

    /** Fenêtre de la consommation récente : la dernière semaine, pour repérer une hausse soudaine. */
    public static final int RECENT_WINDOW_DAYS = 7;

    private ForecastCalculator() {
    }

    /**
     * Calcule la prévision d'un produit.
     *
     * @param currentStock   stock actuel
     * @param minThreshold   seuil minimum du produit
     * @param leadTimeDays   délai de livraison du fournisseur, en jours
     * @param outLast30Days  total des sorties des 30 derniers jours
     * @param outLast7Days   total des sorties des 7 derniers jours
     * @param today          date du jour (fournie par l'appelant pour rester déterministe)
     * @param rules          marge de commande et coefficient de consommation inhabituelle en vigueur
     */
    public static Forecast calculate(int currentStock, int minThreshold, int leadTimeDays,
                                     long outLast30Days, long outLast7Days, LocalDate today, ForecastRules rules) {
        double averageDailyConsumption = (double) outLast30Days / CONSUMPTION_WINDOW_DAYS;
        double recentDailyConsumption = (double) outLast7Days / RECENT_WINDOW_DAYS;
        Double daysUntilStockout = daysUntilStockout(currentStock, averageDailyConsumption);

        return new Forecast(
                averageDailyConsumption,
                recentDailyConsumption,
                daysUntilStockout,
                estimatedStockoutDate(daysUntilStockout, today),
                status(currentStock, minThreshold, leadTimeDays, daysUntilStockout, rules.orderMarginDays()),
                isUnusual(averageDailyConsumption, recentDailyConsumption, rules.unusualConsumptionRatio()));
    }

    /**
     * Stock ÷ consommation moyenne. Un stock nul est déjà épuisé (0 jour), même sans consommation.
     * Sans consommation, la rupture n'arrivera jamais au rythme actuel : null (« indéfini »).
     */
    private static Double daysUntilStockout(int currentStock, double averageDailyConsumption) {
        if (currentStock == 0) {
            return 0.0;
        }
        if (averageDailyConsumption == 0) {
            return null;
        }
        return currentStock / averageDailyConsumption;
    }

    /** Aujourd'hui + nombre de jours ENTIERS : 6,4 jours restants donnent une rupture dans 6 jours. */
    private static LocalDate estimatedStockoutDate(Double daysUntilStockout, LocalDate today) {
        if (daysUntilStockout == null) {
            return null;
        }
        return today.plusDays((long) Math.floor(daysUntilStockout));
    }

    /**
     * Du plus grave au moins grave : le premier cas qui correspond l'emporte.
     * La marge permet de commander AVANT la date limite, pour absorber un retard de livraison ou une hausse de
     * consommation ; sa valeur est réglée par le responsable (page Paramètres, /api/settings).
     */
    private static ForecastStatus status(int currentStock, int minThreshold, int leadTimeDays,
                                         Double daysUntilStockout, int orderMarginDays) {
        if (currentStock == 0) {
            return ForecastStatus.OUT_OF_STOCK;
        }
        // Même une commande passée aujourd'hui arrivera après la rupture
        if (daysUntilStockout != null && daysUntilStockout < leadTimeDays) {
            return ForecastStatus.CRITICAL;
        }
        boolean atOrBelowThreshold = currentStock <= minThreshold;
        boolean stockoutWithinOrderWindow = daysUntilStockout != null
                && daysUntilStockout <= leadTimeDays + orderMarginDays;
        if (atOrBelowThreshold || stockoutWithinOrderWindow) {
            return ForecastStatus.TO_ORDER;
        }
        return ForecastStatus.OK;
    }

    /** Une hausse n'a de sens que par rapport à une consommation habituelle non nulle. */
    private static boolean isUnusual(double averageDailyConsumption, double recentDailyConsumption,
                                     double unusualConsumptionRatio) {
        return averageDailyConsumption > 0
                && recentDailyConsumption > unusualConsumptionRatio * averageDailyConsumption;
    }
}
