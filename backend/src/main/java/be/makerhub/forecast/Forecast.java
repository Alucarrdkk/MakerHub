package be.makerhub.forecast;

import java.time.LocalDate;

/**
 * Résultat brut (non arrondi) du calcul de ForecastCalculator. Les comparaisons se font sur ces
 * valeurs exactes ; l'arrondi n'intervient qu'à l'affichage (ForecastMapper).
 *
 * @param averageDailyConsumption sorties des 30 derniers jours ÷ 30
 * @param recentDailyConsumption  sorties des 7 derniers jours ÷ 7
 * @param daysUntilStockout       stock ÷ consommation moyenne ; null si la consommation moyenne est nulle
 * @param estimatedStockoutDate   aujourd'hui + jours avant rupture (arrondis à l'entier inférieur) ; null si indéfini
 * @param status                  niveau d'urgence
 * @param unusualConsumption      consommation récente anormalement élevée par rapport à la moyenne
 */
public record Forecast(
        double averageDailyConsumption,
        double recentDailyConsumption,
        Double daysUntilStockout,
        LocalDate estimatedStockoutDate,
        ForecastStatus status,
        boolean unusualConsumption) {
}
