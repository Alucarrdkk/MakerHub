package be.makerhub.report;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * TOUS les chiffres du rapport hebdomadaire, calculés en Java par WeeklyReportFactsService (ADR 0003).
 * Ce record est envoyé en JSON au modèle, qui ne fait que rédiger : il ne cherche ni ne calcule rien.
 * Chaque liste est bornée (voir WeeklyReportFactsService) pour garder un message de taille raisonnable.
 */
public record WeeklyReportFacts(
        Period period,
        Movements movements,
        OrdersValidated ordersValidated,
        Deliveries deliveries,
        List<StockoutProduct> stockouts,
        ForecastNextWeek forecastNextWeek,
        List<SupplierToOrder> toOrder) {

    /** Semaine écoulée (du lundi au dimanche) et 7 jours à venir à partir du jour de génération. */
    public record Period(LocalDate weekStart, LocalDate weekEnd, int weekNumber,
                         LocalDate nextWeekStart, LocalDate nextWeekEnd) {
    }

    /** Totaux de la semaine écoulée et produits les plus consommés. */
    public record Movements(long totalIn, long totalOut, long movementCount, List<ConsumedProduct> topConsumed) {
    }

    public record ConsumedProduct(String sku, String name, String unit, long quantityOut) {
    }

    /** Bons validés pendant la semaine (hors bons annulés depuis). */
    public record OrdersValidated(int count, BigDecimal totalAmount, List<ValidatedOrder> orders) {
    }

    public record ValidatedOrder(String reference, String supplierName, BigDecimal totalAmount) {
    }

    /** Livraisons en retard aujourd'hui, et livraisons attendues dans les 7 jours à venir. */
    public record Deliveries(List<LateDelivery> late, List<ExpectedDelivery> expectedNextWeek) {
    }

    public record LateDelivery(String reference, String supplierName, LocalDate expectedDeliveryDate, long daysLate) {
    }

    public record ExpectedDelivery(String reference, String supplierName, LocalDate expectedDeliveryDate) {
    }

    /** Produit en rupture aujourd'hui (stock à 0). */
    public record StockoutProduct(String sku, String name, String unit, String supplierName) {
    }

    /** Ruptures attendues d'ici la fin des 7 jours à venir (ou produits critiques), consommations inhabituelles. */
    public record ForecastNextWeek(List<ExpectedStockout> expectedStockouts, List<UnusualConsumption> unusualConsumption) {
    }

    public record ExpectedStockout(String sku, String name, String unit, String status, int currentStock,
                                   LocalDate estimatedStockoutDate) {
    }

    /** Consommations par jour : moyenne sur 30 jours et récente sur 7 jours (arrondies au centième). */
    public record UnusualConsumption(String sku, String name, String unit, double averageDailyConsumption,
                                     double recentDailyConsumption) {
    }

    /** Commandes à passer chez un fournisseur, avec les quantités proposées par MakerHub. */
    public record SupplierToOrder(String supplierName, List<LineToOrder> lines) {
    }

    /** alreadyInDraft : le produit figure déjà dans un brouillon, il reste à valider. */
    public record LineToOrder(String name, String unit, int proposedQuantity, boolean alreadyInDraft) {
    }
}
