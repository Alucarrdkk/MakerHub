package be.makerhub.report;

import static be.makerhub.common.FrenchFormat.amount;
import static be.makerhub.common.FrenchFormat.quantity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * TOUS les chiffres du rapport hebdomadaire, calculés en Java par WeeklyReportFactsService (ADR 0003).
 * Ce record est envoyé en JSON au modèle, qui ne fait que rédiger : il ne cherche ni ne calcule rien.
 * Chaque liste est bornée (voir WeeklyReportFactsService) pour garder un message de taille raisonnable.
 *
 * Valeurs DÉJÀ RÉDIGÉES pour le modèle : chaque quantité, montant ou durée affiché lui est donné sous forme de
 * libellé français prêt à recopier (« 100 pièces », « 42,00 € », « 2 jours »), sous un nom de champ français
 * (« entrees », « quantiteProposee »…). Constaté en recette : le modèle n'accorde pas les unités et recopie les
 * noms de champs anglais. Les nombres bruts restent dans le record pour les calculs et les tests, mais sont
 * masqués du JSON (@JsonIgnore) : le modèle ne voit que les libellés. Les libellés sont produits par
 * FrenchFormat.quantity / amount, seul endroit où la règle d'accord est écrite.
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

    /**
     * Mouvements de la semaine écoulée. Pas de quantité totale toutes unités confondues (additionner des pièces,
     * des bobines et des litres n'a pas de sens) : des nombres de mouvements, des totaux PAR UNITÉ, et les
     * produits les plus consommés.
     *
     * @param inMovementCount  nombre de mouvements d'entrée
     * @param outMovementCount nombre de mouvements de sortie
     * @param totalsByUnit     quantités entrées et sorties, unité par unité (ordre alphabétique des unités)
     */
    public record Movements(
            @JsonIgnore long inMovementCount,
            @JsonIgnore long outMovementCount,
            @JsonProperty("quantitesParUnite") List<UnitTotals> totalsByUnit,
            @JsonProperty("plusConsommes") List<ConsumedProduct> topConsumed) {

        /** « 12 entrées » : nombre de mouvements d'entrée. */
        @JsonProperty("mouvementsEntree")
        public String inMovementsLabel() {
            return quantity(inMovementCount, "entrée");
        }

        /** « 44 sorties » : nombre de mouvements de sortie. */
        @JsonProperty("mouvementsSortie")
        public String outMovementsLabel() {
            return quantity(outMovementCount, "sortie");
        }
    }

    /** Quantités entrées et sorties pendant la semaine pour tous les produits gérés dans une même unité. */
    public record UnitTotals(
            @JsonProperty("unite") String unit,
            @JsonIgnore long quantityIn,
            @JsonIgnore long quantityOut) {

        @JsonProperty("entrees")
        public String quantityInLabel() {
            return quantity(quantityIn, unit);
        }

        @JsonProperty("sorties")
        public String quantityOutLabel() {
            return quantity(quantityOut, unit);
        }
    }

    public record ConsumedProduct(String sku, String name, @JsonIgnore String unit, @JsonIgnore long quantityOut) {

        @JsonProperty("sorties")
        public String quantityOutLabel() {
            return quantity(quantityOut, unit);
        }
    }

    /** Bons validés pendant la semaine (hors bons annulés depuis). */
    public record OrdersValidated(
            @JsonIgnore int count,
            @JsonIgnore BigDecimal totalAmount,
            List<ValidatedOrder> orders) {

        /** « 2 bons » */
        @JsonProperty("nombre")
        public String countLabel() {
            return quantity(count, "bon");
        }

        /** « 42,00 € » */
        @JsonProperty("montantTotal")
        public String totalAmountLabel() {
            return amount(totalAmount);
        }
    }

    public record ValidatedOrder(String reference, String supplierName, @JsonIgnore BigDecimal totalAmount) {

        @JsonProperty("montant")
        public String totalAmountLabel() {
            return amount(totalAmount);
        }
    }

    /** Livraisons en retard aujourd'hui, et livraisons attendues dans les 7 jours à venir. */
    public record Deliveries(List<LateDelivery> late, List<ExpectedDelivery> expectedNextWeek) {
    }

    public record LateDelivery(String reference, String supplierName, LocalDate expectedDeliveryDate,
                               @JsonIgnore long daysLate) {

        /** « 2 jours » */
        @JsonProperty("retard")
        public String delayLabel() {
            return quantity(daysLate, "jour");
        }
    }

    public record ExpectedDelivery(String reference, String supplierName, LocalDate expectedDeliveryDate) {
    }

    /** Produit en rupture aujourd'hui (stock à 0). */
    public record StockoutProduct(String sku, String name, @JsonIgnore String unit, String supplierName) {
    }

    /** Ruptures attendues d'ici la fin des 7 jours à venir (ou produits critiques), consommations inhabituelles. */
    public record ForecastNextWeek(List<ExpectedStockout> expectedStockouts, List<UnusualConsumption> unusualConsumption) {
    }

    public record ExpectedStockout(String sku, String name, @JsonIgnore String unit, String status,
                                   @JsonIgnore int currentStock, LocalDate estimatedStockoutDate) {

        /** « 3 bobines » : stock actuel. */
        @JsonProperty("stockActuel")
        public String currentStockLabel() {
            return quantity(currentStock, unit);
        }
    }

    /** Consommations par jour : moyenne sur 30 jours et récente sur 7 jours (arrondies au centième). */
    public record UnusualConsumption(String sku, String name, @JsonIgnore String unit,
                                     @JsonIgnore double averageDailyConsumption,
                                     @JsonIgnore double recentDailyConsumption) {

        /** « 0,47 pièce par jour » */
        @JsonProperty("consommationMoyenne")
        public String averageLabel() {
            return quantity(averageDailyConsumption, unit) + " par jour";
        }

        /** « 1,5 pièces par jour » */
        @JsonProperty("consommationRecente")
        public String recentLabel() {
            return quantity(recentDailyConsumption, unit) + " par jour";
        }
    }

    /** Commandes à passer chez un fournisseur, avec les quantités proposées par Prévistock. */
    public record SupplierToOrder(String supplierName, List<LineToOrder> lines) {
    }

    /** alreadyInDraft : le produit figure déjà dans un brouillon, il reste à valider. */
    public record LineToOrder(String name, @JsonIgnore String unit, @JsonIgnore int proposedQuantity,
                              boolean alreadyInDraft) {

        /** « 100 pièces » */
        @JsonProperty("quantiteProposee")
        public String proposedQuantityLabel() {
            return quantity(proposedQuantity, unit);
        }
    }
}
