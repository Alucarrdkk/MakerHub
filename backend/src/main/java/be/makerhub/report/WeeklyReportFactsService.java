package be.makerhub.report;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.ai.tool.StatusLabels;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.order.OrderProposalService;
import be.makerhub.order.ProposalPreview;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.report.WeeklyReportFacts.ConsumedProduct;
import be.makerhub.report.WeeklyReportFacts.Deliveries;
import be.makerhub.report.WeeklyReportFacts.ExpectedDelivery;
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
import be.makerhub.stock.ProductMovementTotals;
import be.makerhub.stock.StockMovementService;

/**
 * Calcule en Java TOUS les chiffres du rapport hebdomadaire (ADR 0003), uniquement à partir des services
 * existants : ce sont donc les mêmes chiffres que ceux des pages Prévisions, Mouvements et Bons de commande.
 * Aucun appel au modèle ici : ces faits sont testables avec une horloge fixe et des données maîtrisées.
 *
 * Semaine écoulée = dernière semaine ISO complète (ReportWeek) ; « semaine suivante » = les 7 jours qui
 * commencent le jour de la génération.
 */
@Service
@Transactional(readOnly = true)
public class WeeklyReportFactsService {

    static final int MAX_TOP_CONSUMED = 10;
    static final int MAX_VALIDATED_ORDERS = 10;
    static final int MAX_DELIVERIES = 10;
    static final int MAX_STOCKOUTS = 15;
    static final int MAX_EXPECTED_STOCKOUTS = 15;
    static final int MAX_UNUSUAL_CONSUMPTIONS = 10;
    static final int MAX_LINES_TO_ORDER = 20;

    private final StockMovementService stockMovementService;
    private final PurchaseOrderService purchaseOrderService;
    private final ForecastService forecastService;
    private final OrderProposalService orderProposalService;
    private final Clock clock;

    public WeeklyReportFactsService(StockMovementService stockMovementService,
                                    PurchaseOrderService purchaseOrderService, ForecastService forecastService,
                                    OrderProposalService orderProposalService, Clock clock) {
        this.stockMovementService = stockMovementService;
        this.purchaseOrderService = purchaseOrderService;
        this.forecastService = forecastService;
        this.orderProposalService = orderProposalService;
        this.clock = clock;
    }

    public WeeklyReportFacts calculate(ReportWeek week) {
        LocalDate today = LocalDate.now(clock);
        LocalDate nextWeekEnd = today.plusDays(6);
        // Déjà triées par urgence (statut, rupture la plus proche, nom)
        List<ForecastResponse> forecasts = forecastService.findAll();
        return new WeeklyReportFacts(
                new Period(week.start(), week.end(), week.weekNumber(), today, nextWeekEnd),
                movements(week),
                ordersValidated(week),
                deliveries(today, nextWeekEnd),
                stockouts(forecasts),
                forecastNextWeek(forecasts, nextWeekEnd),
                toOrder(forecasts));
    }

    /**
     * Mouvements de la semaine : nombres d'entrées et de sorties, quantités totalisées UNITÉ PAR UNITÉ (jamais
     * toutes unités confondues : 450 pièces + 12 bobines ne font pas « 462 unités »), produits les plus consommés.
     */
    private Movements movements(ReportWeek week) {
        List<ProductMovementTotals> totals = stockMovementService.totalsBetween(week.from(), week.to());
        List<ConsumedProduct> topConsumed = totals.stream()
                .filter(product -> product.totalOut() > 0)
                .sorted(Comparator.comparingLong(ProductMovementTotals::totalOut).reversed())
                .limit(MAX_TOP_CONSUMED)
                .map(product -> new ConsumedProduct(product.sku(), product.name(), product.unit(), product.totalOut()))
                .toList();
        return new Movements(
                totals.stream().mapToLong(ProductMovementTotals::inCount).sum(),
                totals.stream().mapToLong(ProductMovementTotals::outCount).sum(),
                totalsByUnit(totals),
                topConsumed);
    }

    /** Quantités entrées et sorties regroupées par unité, dans l'ordre alphabétique des unités. */
    private static List<UnitTotals> totalsByUnit(List<ProductMovementTotals> totals) {
        Map<String, List<ProductMovementTotals>> byUnit = totals.stream()
                .collect(Collectors.groupingBy(ProductMovementTotals::unit, TreeMap::new, Collectors.toList()));
        return byUnit.entrySet().stream()
                .map(entry -> new UnitTotals(entry.getKey(),
                        entry.getValue().stream().mapToLong(ProductMovementTotals::totalIn).sum(),
                        entry.getValue().stream().mapToLong(ProductMovementTotals::totalOut).sum()))
                .toList();
    }

    /** Bons validés pendant la semaine ; un bon annulé depuis n'a finalement pas été commandé, il est écarté. */
    private OrdersValidated ordersValidated(ReportWeek week) {
        List<PurchaseOrderSummary> orders = purchaseOrderService.findValidatedBetween(week.from(), week.to()).stream()
                .filter(order -> order.status() != PurchaseOrderStatus.CANCELLED)
                .toList();
        BigDecimal totalAmount = orders.stream()
                .map(PurchaseOrderSummary::totalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2);
        return new OrdersValidated(orders.size(), totalAmount, orders.stream()
                .limit(MAX_VALIDATED_ORDERS)
                .map(order -> new ValidatedOrder(order.reference(), order.supplierName(), order.totalAmount()))
                .toList());
    }

    /** Bons attendus (déjà triés par livraison prévue) : retards aujourd'hui, et livraisons des 7 jours à venir. */
    private Deliveries deliveries(LocalDate today, LocalDate nextWeekEnd) {
        List<PurchaseOrderSummary> awaiting = purchaseOrderService.findAwaitingDelivery();
        List<LateDelivery> late = awaiting.stream()
                .filter(PurchaseOrderSummary::late)
                .limit(MAX_DELIVERIES)
                .map(order -> new LateDelivery(order.reference(), order.supplierName(), order.expectedDeliveryDate(),
                        ChronoUnit.DAYS.between(order.expectedDeliveryDate(), today)))
                .toList();
        List<ExpectedDelivery> expectedNextWeek = awaiting.stream()
                .filter(order -> !order.late() && !order.expectedDeliveryDate().isAfter(nextWeekEnd))
                .limit(MAX_DELIVERIES)
                .map(order -> new ExpectedDelivery(order.reference(), order.supplierName(), order.expectedDeliveryDate()))
                .toList();
        return new Deliveries(late, expectedNextWeek);
    }

    private static List<StockoutProduct> stockouts(List<ForecastResponse> forecasts) {
        return forecasts.stream()
                .filter(forecast -> forecast.status() == ForecastStatus.OUT_OF_STOCK)
                .limit(MAX_STOCKOUTS)
                .map(forecast -> new StockoutProduct(forecast.sku(), forecast.name(), forecast.unit(),
                        forecast.supplierName()))
                .toList();
    }

    /**
     * Ruptures attendues d'ici la fin des 7 jours à venir, ou produits critiques (rupture avant la livraison
     * la plus rapide) ; les produits déjà en rupture sont dans stockouts. Puis consommations inhabituelles.
     */
    private static ForecastNextWeek forecastNextWeek(List<ForecastResponse> forecasts, LocalDate nextWeekEnd) {
        List<ExpectedStockout> expectedStockouts = forecasts.stream()
                .filter(forecast -> forecast.status() != ForecastStatus.OUT_OF_STOCK)
                .filter(forecast -> forecast.status() == ForecastStatus.CRITICAL
                        || (forecast.estimatedStockoutDate() != null
                            && !forecast.estimatedStockoutDate().isAfter(nextWeekEnd)))
                .limit(MAX_EXPECTED_STOCKOUTS)
                .map(forecast -> new ExpectedStockout(forecast.sku(), forecast.name(), forecast.unit(),
                        StatusLabels.of(forecast.status()), forecast.currentStock(), forecast.estimatedStockoutDate()))
                .toList();
        List<UnusualConsumption> unusual = forecasts.stream()
                .filter(ForecastResponse::unusualConsumption)
                .limit(MAX_UNUSUAL_CONSUMPTIONS)
                .map(forecast -> new UnusualConsumption(forecast.sku(), forecast.name(), forecast.unit(),
                        forecast.averageDailyConsumption(), forecast.recentDailyConsumption()))
                .toList();
        return new ForecastNextWeek(expectedStockouts, unusual);
    }

    /**
     * Commandes à passer, regroupées par fournisseur (ordre alphabétique) : les 20 lignes les plus urgentes dont
     * la quantité proposée est positive. Mêmes quantités que la génération des propositions (aperçu sans écriture).
     */
    private List<SupplierToOrder> toOrder(List<ForecastResponse> forecasts) {
        Map<Long, Integer> urgencyRank = IntStream.range(0, forecasts.size()).boxed()
                .collect(Collectors.toMap(index -> forecasts.get(index).productId(), Function.identity()));
        Map<String, List<LineToOrder>> linesBySupplier = orderProposalService.previewProposals().stream()
                .filter(preview -> preview.proposedQuantity() > 0)
                .sorted(Comparator.comparing(preview -> urgencyRank.getOrDefault(preview.productId(), Integer.MAX_VALUE)))
                .limit(MAX_LINES_TO_ORDER)
                .collect(Collectors.groupingBy(ProposalPreview::supplierName, TreeMap::new,
                        Collectors.mapping(preview -> new LineToOrder(preview.name(), preview.unit(),
                                preview.proposedQuantity(), preview.alreadyInDraft()), Collectors.toList())));
        return linesBySupplier.entrySet().stream()
                .map(entry -> new SupplierToOrder(entry.getKey(), entry.getValue()))
                .toList();
    }
}
