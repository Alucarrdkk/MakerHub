package be.makerhub.forecast.dto;

import java.time.LocalDate;

import be.makerhub.forecast.ForecastStatus;

/**
 * Prévision de rupture d'un produit telle qu'elle est renvoyée par l'API.
 * Les informations du produit et de son fournisseur sont incluses pour que la page s'affiche sans
 * autre appel. Les nombres sont arrondis pour l'affichage (consommations au centième, jours au dixième
 * vers le bas). daysUntilStockout et estimatedStockoutDate valent null si aucune consommation et stock > 0 ;
 * avec un stock à 0, ils valent 0 et la date du jour.
 */
public record ForecastResponse(
        Long productId,
        String sku,
        String name,
        String unit,
        int currentStock,
        int minThreshold,
        String supplierName,
        int leadTimeDays,
        double averageDailyConsumption,
        double recentDailyConsumption,
        Double daysUntilStockout,
        LocalDate estimatedStockoutDate,
        ForecastStatus status,
        boolean unusualConsumption) {
}
