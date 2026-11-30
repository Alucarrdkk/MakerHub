package be.makerhub.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import be.makerhub.IntegrationTest;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.order.OrderProposalService;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.stock.StockMovementService;

/**
 * Faits du rapport sur les données de démo, avec une horloge FIXE (le lundi de la semaine qui suit la semaine
 * étudiée, 7 h) : chaque bloc est comparé aux services, et les totaux à une requête SQL indépendante.
 * La semaine étudiée est la dernière semaine complète, qui contient toujours des mouvements dans le seed.
 */
class WeeklyReportFactsIntegrationTest extends IntegrationTest {

    @Autowired
    private StockMovementService stockMovementService;
    @Autowired
    private PurchaseOrderService purchaseOrderService;
    @Autowired
    private ForecastService forecastService;
    @Autowired
    private OrderProposalService orderProposalService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private Clock clock;

    @Test
    void facts_matchTheServicesAndAnIndependentSqlCount() {
        ReportWeek week = ReportWeek.lastCompleted(clock);
        // Lundi suivant la semaine étudiée, 7 h : horloge fixe, comme la tâche planifiée
        LocalDate generationDay = week.start().plusWeeks(1);
        Clock monday = Clock.fixed(LocalDateTime.of(generationDay, LocalTime.of(7, 0))
                .atZone(clock.getZone()).toInstant(), clock.getZone());
        WeeklyReportFactsService factsService = new WeeklyReportFactsService(stockMovementService,
                purchaseOrderService, forecastService, orderProposalService, monday);

        WeeklyReportFacts facts = factsService.calculate(week);

        assertThat(facts.period()).isEqualTo(new WeeklyReportFacts.Period(week.start(), week.end(), week.weekNumber(),
                generationDay, generationDay.plusDays(6)));

        // Mouvements : nombres identiques à une requête SQL écrite indépendamment de la requête JPQL
        Map<String, Object> sql = jdbcTemplate.queryForMap("""
                SELECT count(*) FILTER (WHERE type = 'IN')  AS in_count,
                       count(*) FILTER (WHERE type = 'OUT') AS out_count
                FROM stock_movements WHERE created_at >= ? AND created_at < ?""",
                Timestamp.from(week.from()), Timestamp.from(week.to()));
        assertThat(facts.movements().inMovementCount()).isEqualTo(((Number) sql.get("in_count")).longValue());
        assertThat(facts.movements().outMovementCount()).isEqualTo(((Number) sql.get("out_count")).longValue())
                .isPositive();
        // Quantités totalisées unité par unité (données de démo : plusieurs unités), comparées à un GROUP BY SQL
        List<String> expectedUnits = jdbcTemplate.queryForList("""
                SELECT p.unit || ' : ' || coalesce(sum(m.quantity) FILTER (WHERE m.type = 'IN'), 0)
                       || ' / ' || coalesce(sum(m.quantity) FILTER (WHERE m.type = 'OUT'), 0)
                FROM stock_movements m JOIN products p ON p.id = m.product_id
                WHERE m.created_at >= ? AND m.created_at < ?
                GROUP BY p.unit""",
                String.class, Timestamp.from(week.from()), Timestamp.from(week.to()));
        assertThat(facts.movements().totalsByUnit())
                .extracting(unit -> unit.unit() + " : " + unit.quantityIn() + " / " + unit.quantityOut())
                .containsExactlyInAnyOrderElementsOf(expectedUnits)
                .hasSizeGreaterThan(1);
        assertThat(facts.movements().topConsumed()).hasSizeLessThanOrEqualTo(10)
                .extracting(WeeklyReportFacts.ConsumedProduct::quantityOut)
                .isSortedAccordingTo((first, second) -> Long.compare(second, first));

        // Bons validés pendant la semaine, sans ceux annulés depuis
        List<PurchaseOrderSummary> validated = purchaseOrderService.findValidatedBetween(week.from(), week.to())
                .stream().filter(order -> order.status() != PurchaseOrderStatus.CANCELLED).toList();
        assertThat(facts.ordersValidated().count()).isEqualTo(validated.size());
        assertThat(facts.ordersValidated().totalAmount()).isEqualByComparingTo(validated.stream()
                .map(PurchaseOrderSummary::totalAmount).reduce(BigDecimal.ZERO, BigDecimal::add));

        // Ruptures : celles de la page Prévisions
        assertThat(facts.stockouts()).extracting(WeeklyReportFacts.StockoutProduct::sku)
                .containsExactlyElementsOf(forecastService.findAll().stream()
                        .filter(forecast -> forecast.status() == ForecastStatus.OUT_OF_STOCK)
                        .limit(15).map(ForecastResponse::sku).toList())
                .contains("FIL-TPU-RED");

        // Retards : les bons attendus en retard (données de démo : au moins un), dans le même ordre
        assertThat(facts.deliveries().late()).extracting(WeeklyReportFacts.LateDelivery::reference)
                .containsExactlyElementsOf(purchaseOrderService.findAwaitingDelivery().stream()
                        .filter(PurchaseOrderSummary::late).limit(10).map(PurchaseOrderSummary::reference).toList())
                .isNotEmpty();

        // Commandes à passer : uniquement des quantités positives, 20 lignes au plus
        assertThat(facts.toOrder()).flatExtracting(WeeklyReportFacts.SupplierToOrder::lines)
                .hasSizeLessThanOrEqualTo(20)
                .allSatisfy(line -> assertThat(line.proposedQuantity()).isPositive());
    }

    /** Requête agrégée des mouvements, produit par produit, comparée à un GROUP BY SQL écrit à la main. */
    @Test
    void totalsBetween_matchesAnIndependentSqlAggregatePerProduct() {
        ReportWeek week = ReportWeek.lastCompleted(clock);
        Instant from = week.from().minusSeconds(30L * 24 * 3600);

        // « produit : entrées / sorties / nombre d'entrées / nombre de sorties », triés par nom comme la requête testée
        List<String> expected = jdbcTemplate.queryForList("""
                SELECT p.sku || ' : ' || coalesce(sum(m.quantity) FILTER (WHERE m.type = 'IN'), 0)
                       || ' / ' || coalesce(sum(m.quantity) FILTER (WHERE m.type = 'OUT'), 0)
                       || ' / ' || count(*) FILTER (WHERE m.type = 'IN') || ' / ' || count(*) FILTER (WHERE m.type = 'OUT')
                FROM stock_movements m JOIN products p ON p.id = m.product_id
                WHERE m.created_at >= ? AND m.created_at < ?
                GROUP BY p.id, p.sku, p.name ORDER BY p.name""",
                String.class, Timestamp.from(from), Timestamp.from(week.to()));

        List<String> actual = stockMovementService.totalsBetween(from, week.to()).stream()
                .map(total -> total.sku() + " : " + total.totalIn() + " / " + total.totalOut() + " / "
                        + total.inCount() + " / " + total.outCount())
                .toList();

        assertThat(actual).isEqualTo(expected).isNotEmpty();
    }
}
