package be.makerhub.forecast;

/**
 * Valeurs réglables des règles de prévision (paramètres de gestion), passées à ForecastCalculator.
 * Le calculateur reste une fonction pure : il reçoit ces valeurs au lieu d'aller les lire.
 *
 * @param orderMarginDays         marge ajoutée au délai de livraison du produit pour le statut « à commander »
 * @param unusualConsumptionRatio consommation récente au-delà de ce coefficient × la moyenne = hausse inhabituelle
 */
public record ForecastRules(int orderMarginDays, double unusualConsumptionRatio) {
}
