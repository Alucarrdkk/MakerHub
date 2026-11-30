package be.makerhub.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import be.makerhub.report.WeeklyReportFacts.ConsumedProduct;
import be.makerhub.report.WeeklyReportFacts.Deliveries;
import be.makerhub.report.WeeklyReportFacts.ExpectedStockout;
import be.makerhub.report.WeeklyReportFacts.ForecastNextWeek;
import be.makerhub.report.WeeklyReportFacts.LateDelivery;
import be.makerhub.report.WeeklyReportFacts.LineToOrder;
import be.makerhub.report.WeeklyReportFacts.Movements;
import be.makerhub.report.WeeklyReportFacts.OrdersValidated;
import be.makerhub.report.WeeklyReportFacts.Period;
import be.makerhub.report.WeeklyReportFacts.StockoutProduct;
import be.makerhub.report.WeeklyReportFacts.SupplierToOrder;
import be.makerhub.report.WeeklyReportFacts.UnitTotals;
import be.makerhub.report.WeeklyReportFacts.UnusualConsumption;
import be.makerhub.report.WeeklyReportFacts.ValidatedOrder;

/**
 * JSON des faits tel que le modèle le reçoit : chaque quantité, montant ou durée est un libellé français déjà
 * accordé, sous un nom de champ français, et les nombres bruts n'y apparaissent pas (retour de recette :
 * le modèle écrivait « 100 pièce » et « 0 quantité in »).
 */
class WeeklyReportFactsJsonTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 23);

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void factsJson_givesReadyToCopyFrenchLabelsAndHidesRawNumbers() {
        JsonNode json = jsonMapper.readTree(jsonMapper.writeValueAsString(facts()));

        JsonNode movements = json.get("movements");
        assertThat(movements.get("mouvementsEntree").asString()).isEqualTo("12 entrées");
        assertThat(movements.get("mouvementsSortie").asString()).isEqualTo("1 sortie");
        JsonNode bobines = movements.get("quantitesParUnite").get(0);
        assertThat(bobines.get("unite").asString()).isEqualTo("bobine");
        assertThat(bobines.get("entrees").asString()).isEqualTo("0 bobine");
        assertThat(bobines.get("sorties").asString()).isEqualTo("11 bobines");
        assertThat(movements.get("plusConsommes").get(0).get("sorties").asString()).isEqualTo("100 pièces");

        assertThat(json.at("/ordersValidated/nombre").asString()).isEqualTo("2 bons");
        assertThat(json.at("/ordersValidated/montantTotal").asString()).isEqualTo("42,00 €");
        assertThat(json.at("/ordersValidated/orders/0/montant").asString()).isEqualTo("20,00 €");
        assertThat(json.at("/deliveries/late/0/retard").asString()).isEqualTo("2 jours");
        assertThat(json.at("/forecastNextWeek/expectedStockouts/0/stockActuel").asString()).isEqualTo("6 litres");
        assertThat(json.at("/forecastNextWeek/unusualConsumption/0/consommationMoyenne").asString())
                .isEqualTo("0,47 pièce par jour");
        assertThat(json.at("/forecastNextWeek/unusualConsumption/0/consommationRecente").asString())
                .isEqualTo("1,5 pièces par jour");
        assertThat(json.at("/toOrder/0/lines/0/quantiteProposee").asString()).isEqualTo("8 bobines");

        // Aucun nombre brut ni nom de champ anglais de quantité : le modèle n'a rien à accorder ni à traduire
        String raw = json.toString();
        assertThat(raw).doesNotContain("quantityIn", "quantityOut", "totalsByUnit", "topConsumed", "inMovementCount",
                "proposedQuantity", "currentStock", "daysLate", "totalAmount", "averageDailyConsumption", "\"unit\"",
                "\"count\"");
    }

    private static WeeklyReportFacts facts() {
        return new WeeklyReportFacts(
                new Period(MONDAY, MONDAY.plusDays(6), 48, MONDAY.plusWeeks(1), MONDAY.plusDays(13)),
                new Movements(12, 1,
                        List.of(new UnitTotals("bobine", 0, 11), new UnitTotals("pièce", 620, 436)),
                        List.of(new ConsumedProduct("VIS-M3-10", "Vis M3", "pièce", 100))),
                new OrdersValidated(2, new BigDecimal("42.00"), List.of(
                        new ValidatedOrder("BC-2026-0320", "Visserie Express", new BigDecimal("20.00")))),
                new Deliveries(List.of(new LateDelivery("BC-2026-0318", "ElectroComposants", MONDAY, 2)), List.of()),
                List.of(new StockoutProduct("FIL-TPU-RED", "TPU rouge", "bobine", "Filaments Benelux")),
                new ForecastNextWeek(
                        List.of(new ExpectedStockout("ALC-ISO", "Alcool", "litre", "critique", 6, MONDAY.plusDays(9))),
                        List.of(new UnusualConsumption("VIS-M4", "Vis M4", "pièce", 0.47, 1.5))),
                List.of(new SupplierToOrder("Filaments Benelux",
                        List.of(new LineToOrder("PLA noir", "bobine", 8, false)))));
    }
}
