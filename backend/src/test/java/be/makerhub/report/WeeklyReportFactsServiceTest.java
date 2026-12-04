package be.makerhub.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.order.OrderProposalService;
import be.makerhub.order.ProposalPreview;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.report.WeeklyReportFacts.ConsumedProduct;
import be.makerhub.report.WeeklyReportFacts.LineToOrder;
import be.makerhub.report.WeeklyReportFacts.SupplierToOrder;
import be.makerhub.stock.ProductMovementTotals;
import be.makerhub.stock.StockMovementService;

/**
 * Chiffres du rapport hebdomadaire calculés en Java (ADR 0003), avec une horloge fixe et des données maîtrisées
 * (services simulés) : totaux, classements, filtres et bornes de chaque bloc.
 */
@ExtendWith(MockitoExtension.class)
class WeeklyReportFactsServiceTest {

    private static final ZoneId BRUSSELS = ZoneId.of("Europe/Brussels");
    /** Génération le lundi 30 novembre 2026 à 7 h : semaine écoulée du 23 au 29, 7 jours à venir du 30 au 6. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T06:00:00Z"), BRUSSELS);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
    private static final ReportWeek WEEK = ReportWeek.of(LocalDate.of(2026, 11, 23), BRUSSELS);

    @Mock
    private StockMovementService stockMovementService;
    @Mock
    private PurchaseOrderService purchaseOrderService;
    @Mock
    private ForecastService forecastService;
    @Mock
    private OrderProposalService orderProposalService;

    private WeeklyReportFactsService factsService;

    @BeforeEach
    void setUp() {
        factsService = new WeeklyReportFactsService(stockMovementService, purchaseOrderService, forecastService,
                orderProposalService, CLOCK);
    }

    @Test
    void period_coversTheLastWeekAndTheSevenDaysFromToday() {
        givenNothing();

        WeeklyReportFacts.Period period = factsService.calculate(WEEK).period();

        assertThat(period).isEqualTo(new WeeklyReportFacts.Period(LocalDate.of(2026, 11, 23),
                LocalDate.of(2026, 11, 29), 48, TODAY, LocalDate.of(2026, 12, 6)));
    }

    /** 12 produits ont bougé, dont un sans sortie : totaux sur tous, top 10 des sorties décroissantes. */
    @Test
    void movements_sumAllProductsAndRankTheTenMostConsumed() {
        givenNothing();
        List<ProductMovementTotals> totals = new ArrayList<>(IntStream.rangeClosed(1, 11)
                .mapToObj(id -> new ProductMovementTotals((long) id, "SKU-" + id, "Produit " + id, "pièce",
                        id, id * 2L, 1, 2))
                .toList());
        totals.add(new ProductMovementTotals(12L, "SKU-12", "Produit 12", "pièce", 50, 0, 1, 0));
        when(stockMovementService.totalsBetween(WEEK.from(), WEEK.to())).thenReturn(totals);

        WeeklyReportFacts.Movements movements = factsService.calculate(WEEK).movements();

        // Mouvements : 11 + 1 = 12 entrées, 11 × 2 = 22 sorties ; une seule unité : entrées 1 + … + 11 + 50 = 116,
        // sorties 2 × (1 + … + 11) = 132
        assertThat(movements.inMovementCount()).isEqualTo(12);
        assertThat(movements.outMovementCount()).isEqualTo(22);
        assertThat(movements.totalsByUnit()).containsExactly(new WeeklyReportFacts.UnitTotals("pièce", 116, 132));
        assertThat(movements.topConsumed()).hasSize(WeeklyReportFactsService.MAX_TOP_CONSUMED)
                .extracting(ConsumedProduct::quantityOut)
                .containsExactly(22L, 20L, 18L, 16L, 14L, 12L, 10L, 8L, 6L, 4L);
        assertThat(movements.topConsumed().getFirst())
                .isEqualTo(new ConsumedProduct("SKU-11", "Produit 11", "pièce", 22));
    }

    /**
     * Retour de recette : « 620 unités » additionnait des pièces, des bobines et des litres. Les quantités sont
     * totalisées unité par unité (ordre alphabétique), jamais toutes unités confondues.
     */
    @Test
    void movements_totalQuantitiesPerUnitNeverAcrossUnits() {
        givenNothing();
        when(stockMovementService.totalsBetween(WEEK.from(), WEEK.to())).thenReturn(List.of(
                new ProductMovementTotals(1L, "VIS-M3", "Vis M3", "pièce", 400, 100, 2, 3),
                new ProductMovementTotals(2L, "FIL-PLA", "PLA noir", "bobine", 12, 4, 1, 2),
                new ProductMovementTotals(3L, "ALC-ISO", "Alcool", "litre", 0, 3, 0, 1),
                new ProductMovementTotals(4L, "ECR-M3", "Écrou M3", "pièce", 0, 60, 0, 1)));

        WeeklyReportFacts.Movements movements = factsService.calculate(WEEK).movements();

        assertThat(movements.totalsByUnit()).containsExactly(
                new WeeklyReportFacts.UnitTotals("bobine", 12, 4),
                new WeeklyReportFacts.UnitTotals("litre", 0, 3),
                new WeeklyReportFacts.UnitTotals("pièce", 400, 160));
        assertThat(movements.inMovementCount()).isEqualTo(3);
        assertThat(movements.outMovementCount()).isEqualTo(7);
    }

    /** Un bon validé pendant la semaine puis annulé n'a pas été commandé : il est écarté du bilan. */
    @Test
    void ordersValidated_excludeCancelledOrdersFromCountAndAmount() {
        givenNothing();
        when(purchaseOrderService.findValidatedBetween(WEEK.from(), WEEK.to())).thenReturn(List.of(
                order(1, PurchaseOrderStatus.VALIDATED, null, false, "10.00"),
                order(2, PurchaseOrderStatus.CANCELLED, null, false, "99.00"),
                order(3, PurchaseOrderStatus.RECEIVED, null, false, "20.5")));

        WeeklyReportFacts.OrdersValidated validated = factsService.calculate(WEEK).ordersValidated();

        assertThat(validated.count()).isEqualTo(2);
        assertThat(validated.totalAmount()).isEqualTo(new BigDecimal("30.50"));
        assertThat(validated.orders()).extracting(WeeklyReportFacts.ValidatedOrder::reference)
                .containsExactly("BC-2026-0001", "BC-2026-0003");
    }

    @Test
    void ordersValidated_withNoOrder_haveAZeroAmountWithTwoDecimals() {
        givenNothing();

        assertThat(factsService.calculate(WEEK).ordersValidated().totalAmount()).isEqualTo(new BigDecimal("0.00"));
    }

    /** Retards comptés en jours jusqu'à aujourd'hui ; livraisons attendues au plus tard dans 6 jours. */
    @Test
    void deliveries_splitLateOrdersAndThoseExpectedWithinTheNextSevenDays() {
        givenNothing();
        when(purchaseOrderService.findAwaitingDelivery()).thenReturn(List.of(
                order(1, PurchaseOrderStatus.VALIDATED, TODAY.minusDays(5), true, "10.00"),
                order(2, PurchaseOrderStatus.PARTIALLY_RECEIVED, TODAY, false, "10.00"),
                order(3, PurchaseOrderStatus.VALIDATED, LocalDate.of(2026, 12, 6), false, "10.00"),
                order(4, PurchaseOrderStatus.VALIDATED, LocalDate.of(2026, 12, 7), false, "10.00")));

        WeeklyReportFacts.Deliveries deliveries = factsService.calculate(WEEK).deliveries();

        assertThat(deliveries.late()).containsExactly(new WeeklyReportFacts.LateDelivery("BC-2026-0001",
                "Visserie Express", LocalDate.of(2026, 11, 25), 5));
        assertThat(deliveries.expectedNextWeek()).extracting(WeeklyReportFacts.ExpectedDelivery::reference)
                .containsExactly("BC-2026-0002", "BC-2026-0003");
    }

    /**
     * Ruptures du jour, ruptures attendues d'ici la fin des 7 jours (ou produits critiques) et consommations
     * inhabituelles, dans l'ordre d'urgence des prévisions.
     */
    @Test
    void forecasts_listStockoutsExpectedStockoutsAndUnusualConsumption() {
        givenNothing();
        when(forecastService.findAll()).thenReturn(List.of(
                forecast(1, ForecastStatus.OUT_OF_STOCK, 0, TODAY, false),
                // Critique : retenu même si la rupture tombe après les 7 jours
                forecast(2, ForecastStatus.CRITICAL, 4, LocalDate.of(2026, 12, 20), false),
                forecast(3, ForecastStatus.TO_ORDER, 3, LocalDate.of(2026, 12, 6), true),
                forecast(4, ForecastStatus.TO_ORDER, 8, LocalDate.of(2026, 12, 7), false),
                forecast(5, ForecastStatus.OK, 40, null, true)));
        when(orderProposalService.previewProposals()).thenReturn(List.of());

        WeeklyReportFacts facts = factsService.calculate(WEEK);

        assertThat(facts.stockouts()).containsExactly(
                new WeeklyReportFacts.StockoutProduct("SKU-1", "Produit 1", "pièce", "Fournisseur 1"));
        assertThat(facts.forecastNextWeek().expectedStockouts())
                .containsExactly(
                        new WeeklyReportFacts.ExpectedStockout("SKU-2", "Produit 2", "pièce", "critique", 4,
                                LocalDate.of(2026, 12, 20)),
                        new WeeklyReportFacts.ExpectedStockout("SKU-3", "Produit 3", "pièce", "à commander", 3,
                                LocalDate.of(2026, 12, 6)));
        assertThat(facts.forecastNextWeek().unusualConsumption())
                .extracting(WeeklyReportFacts.UnusualConsumption::sku).containsExactly("SKU-3", "SKU-5");
    }

    @Test
    void stockouts_areLimitedToFifteen() {
        givenNothing();
        when(forecastService.findAll()).thenReturn(IntStream.rangeClosed(1, 20)
                .mapToObj(id -> forecast(id, ForecastStatus.OUT_OF_STOCK, 0, TODAY, false)).toList());
        when(orderProposalService.previewProposals()).thenReturn(List.of());

        assertThat(factsService.calculate(WEEK).stockouts()).hasSize(WeeklyReportFactsService.MAX_STOCKOUTS);
    }

    /**
     * Commandes à passer, par fournisseur (ordre alphabétique), lignes dans l'ordre d'urgence ; une quantité
     * nulle (besoin couvert) n'est pas une commande à passer.
     */
    @Test
    void toOrder_groupsPositiveProposalsBySupplierInUrgencyOrder() {
        givenNothing();
        when(forecastService.findAll()).thenReturn(List.of(
                forecast(1, ForecastStatus.OUT_OF_STOCK, 0, TODAY, false),
                forecast(2, ForecastStatus.CRITICAL, 4, TODAY.plusDays(2), false),
                forecast(3, ForecastStatus.TO_ORDER, 3, TODAY.plusDays(9), false),
                forecast(4, ForecastStatus.TO_ORDER, 3, TODAY.plusDays(9), false)));
        // Aperçu trié par nom de produit (ordre du service) : le rapport le remet dans l'ordre d'urgence
        when(orderProposalService.previewProposals()).thenReturn(List.of(
                preview(4, "Visserie Express", 200, false),
                preview(3, "Visserie Express", 100, false),
                preview(2, "ElectroComposants", 10, false),
                preview(1, "Filaments Benelux", 4, true),
                preview(5, "Atelier Fournitures", 0, false)));

        List<SupplierToOrder> toOrder = factsService.calculate(WEEK).toOrder();

        assertThat(toOrder).extracting(SupplierToOrder::supplierName)
                .containsExactly("ElectroComposants", "Filaments Benelux", "Visserie Express");
        assertThat(toOrder.get(1).lines()).containsExactly(new LineToOrder("Produit 1", "pièce", 4, true));
        assertThat(toOrder.get(2).lines()).extracting(LineToOrder::name).containsExactly("Produit 3", "Produit 4");
    }

    /** 25 lignes positives : seules les 20 plus urgentes sont gardées. */
    @Test
    void toOrder_keepsTheTwentyMostUrgentLines() {
        givenNothing();
        when(forecastService.findAll()).thenReturn(IntStream.rangeClosed(1, 25)
                .mapToObj(id -> forecast(id, ForecastStatus.TO_ORDER, 3, TODAY.plusDays(9), false)).toList());
        // Ordre inverse de l'urgence
        when(orderProposalService.previewProposals()).thenReturn(IntStream.iterate(25, id -> id >= 1, id -> id - 1)
                .mapToObj(id -> preview(id, "Visserie Express", 10, false)).toList());

        List<LineToOrder> lines = factsService.calculate(WEEK).toOrder().getFirst().lines();

        assertThat(lines).hasSize(WeeklyReportFactsService.MAX_LINES_TO_ORDER)
                .extracting(LineToOrder::name).startsWith("Produit 1", "Produit 2").endsWith("Produit 20");
    }

    // ---------- Données ----------

    /** Par défaut, aucune donnée ; chaque test ne décrit que le bloc qu'il vérifie. */
    private void givenNothing() {
        lenient().when(stockMovementService.totalsBetween(WEEK.from(), WEEK.to()))
                .thenReturn(List.of());
        lenient().when(purchaseOrderService.findValidatedBetween(WEEK.from(), WEEK.to()))
                .thenReturn(List.of());
        lenient().when(purchaseOrderService.findAwaitingDelivery()).thenReturn(List.of());
        lenient().when(forecastService.findAll()).thenReturn(List.of());
        lenient().when(orderProposalService.previewProposals()).thenReturn(List.of());
    }

    private static PurchaseOrderSummary order(int id, PurchaseOrderStatus status, LocalDate expected, boolean late,
                                              String amount) {
        return new PurchaseOrderSummary((long) id, "BC-2026-%04d".formatted(id), 3L, "Visserie Express", status,
                Instant.parse("2026-11-20T09:00:00Z"), Instant.parse("2026-11-24T09:00:00Z"), expected, late, 1,
                new BigDecimal(amount), null);
    }

    private static ForecastResponse forecast(int id, ForecastStatus status, int stock, LocalDate stockoutDate,
                                             boolean unusual) {
        return new ForecastResponse((long) id, "SKU-" + id, "Produit " + id, "pièce", stock, 5, "Fournisseur " + id,
                4, 1.25, unusual ? 2.5 : 1.0, stockoutDate == null ? null : 2.0, stockoutDate, status, unusual);
    }

    private static ProposalPreview preview(int productId, String supplier, int quantity, boolean alreadyInDraft) {
        return new ProposalPreview((long) productId, "SKU-" + productId, "Produit " + productId, "pièce", 1L,
                supplier, 0, quantity, "Justification", alreadyInDraft);
    }
}
