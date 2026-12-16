package be.makerhub.ai.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.test.util.ReflectionTestUtils;

import be.makerhub.ai.AssistantTurn;
import be.makerhub.ai.tool.DraftPreparation.DraftLine;
import be.makerhub.common.PageResponse;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.dashboard.DashboardService;
import be.makerhub.forecast.Forecast;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.order.OrderProposalService;
import be.makerhub.order.ProposalPreview;
import be.makerhub.order.PurchaseOrderApprovalService;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.ReceptionService;
import be.makerhub.order.dto.ProposalResponse;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderLineResponse;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.Product;
import be.makerhub.product.ProductService;
import be.makerhub.product.VatRate;
import be.makerhub.product.dto.ProductResponse;
import be.makerhub.stock.StockMovementService;
import be.makerhub.supplier.Supplier;
import be.makerhub.supplier.SupplierService;
import be.makerhub.supplier.dto.SupplierResponse;
import be.makerhub.user.Role;

/**
 * Tests unitaires des outils de l'assistant (services simulés) : liste exacte des outils exposés au modèle,
 * listes bornées avec leur total, bornes des paramètres, conversions (libellés, dates, ratio).
 * Les valeurs réelles sur les données de démo sont vérifiées par AssistantToolsIntegrationTest.
 */
@ExtendWith(MockitoExtension.class)
class AssistantToolsTest {

    /** Lundi 30 novembre 2026, 10 h à Bruxelles. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T09:00:00Z"), ZoneId.of("Europe/Brussels"));
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    @Mock
    private DashboardService dashboardService;
    @Mock
    private ProductService productService;
    @Mock
    private SupplierService supplierService;
    @Mock
    private ForecastService forecastService;
    @Mock
    private OrderProposalService orderProposalService;
    @Mock
    private PurchaseOrderService purchaseOrderService;
    @Mock
    private StockMovementService stockMovementService;

    private AssistantTools tools;
    private AssistantTurn turn;
    private ToolContext context;

    @BeforeEach
    void setUp() {
        // Vrai ProductsToOrderFinder sur les services simulés : les tests de getProductsToOrder couvrent son calcul
        tools = new AssistantTools(dashboardService, productService, supplierService, forecastService,
                orderProposalService, new ProductsToOrderFinder(forecastService, orderProposalService),
                purchaseOrderService, stockMovementService, CLOCK);
        turn = new AssistantTurn("magasinier", Role.MAGASINIER);
        context = new ToolContext(Map.of(AssistantTurn.CONTEXT_KEY, turn));
    }

    // ---------- Outils exposés au modèle ----------

    /**
     * Garantie par construction : exactement ces 9 outils, dont un seul écrit (un brouillon). Aucun outil
     * de validation, d'annulation, de suppression, de réception ni de mouvement de stock n'existe.
     */
    @Test
    void exposedTools_areExactlyTheNineDesignedTools() {
        ToolCallback[] callbacks = ToolCallbacks.from(tools);

        assertThat(Arrays.stream(callbacks).map(callback -> callback.getToolDefinition().name()))
                .containsExactlyInAnyOrder("getStockOverview", "findProducts", "findSuppliers",
                        "getProductsToOrder", "getProductDetail", "getRecentMovements", "getOpenOrders",
                        "getOrderDetail", "prepareDraftOrder");
    }

    /** Le toolContext (utilisateur, collecteur) n'est jamais un paramètre visible ni modifiable par le modèle. */
    @Test
    void exposedTools_neverShowTheToolContextToTheModel() {
        for (ToolCallback callback : ToolCallbacks.from(tools)) {
            assertThat(callback.getToolDefinition().inputSchema())
                    .as(callback.getToolDefinition().name())
                    .doesNotContainIgnoringCase("toolContext")
                    .doesNotContain("username", "assistantTurn");
        }
        ToolCallback prepare = Arrays.stream(ToolCallbacks.from(tools))
                .filter(callback -> callback.getToolDefinition().name().equals("prepareDraftOrder"))
                .findFirst().orElseThrow();
        assertThat(prepare.getToolDefinition().inputSchema()).contains("supplierId");
        assertThat(prepare.getToolDefinition().description()).contains("BROUILLON", "n'est PAS validé");
    }

    /**
     * Le circuit d'approbation reste hors de portée de l'IA : aucun outil ne valide, soumet, approuve, refuse,
     * retire, annule, supprime, réceptionne ni solde un bon, et les outils n'ont même pas accès aux services qui
     * le font (garantie par construction, pas seulement par les consignes).
     */
    @Test
    void exposedTools_canNeverDecideOnAnOrder() {
        assertThat(Arrays.stream(ToolCallbacks.from(tools)).map(callback -> callback.getToolDefinition().name()))
                .noneMatch(name -> name.toLowerCase(Locale.ROOT)
                        .matches(".*(validat|submit|approv|reject|withdraw|cancel|delete|receiv|close).*"));
        assertThat(Arrays.stream(AssistantTools.class.getDeclaredFields()).map(Field::getType))
                .doesNotContain(PurchaseOrderApprovalService.class, ReceptionService.class);
        assertThat(Arrays.stream(AssistantTools.class.getDeclaredConstructors())
                .flatMap(constructor -> Arrays.stream(constructor.getParameterTypes())))
                .doesNotContain(PurchaseOrderApprovalService.class, ReceptionService.class);
    }

    /** La description de getOpenOrders annonce les bons à approuver, pour que le modèle sache où les trouver. */
    @Test
    void getOpenOrdersDescription_mentionsOrdersWaitingForApproval() {
        ToolCallback openOrders = Arrays.stream(ToolCallbacks.from(tools))
                .filter(callback -> callback.getToolDefinition().name().equals("getOpenOrders"))
                .findFirst().orElseThrow();

        assertThat(openOrders.getToolDefinition().description())
                .contains("attendent l'approbation d'un responsable", "10 bons à approuver");
    }

    /** Le délai renvoyé par getProductDetail est celui du produit (étape 17) : sinon le modèle le cite comme « délai du fournisseur ». */
    @Test
    void getProductDetailDescription_presentsTheLeadTimeAsTheProducts() {
        ToolCallback productDetail = Arrays.stream(ToolCallbacks.from(tools))
                .filter(callback -> callback.getToolDefinition().name().equals("getProductDetail"))
                .findFirst().orElseThrow();

        assertThat(productDetail.getToolDefinition().description())
                .contains("délai de livraison DU PRODUIT", "pas un délai du fournisseur")
                .doesNotContain("fournisseur et délai");
    }

    // ---------- Listes bornées et totaux ----------

    @Test
    void findProducts_returnsAtMostTenProductsWithTheTotalCount() {
        List<ProductResponse> fifteen = IntStream.rangeClosed(1, 15).mapToObj(AssistantToolsTest::product).toList();
        when(productService.findAll("vis")).thenReturn(fifteen);

        ProductSearchResult result = tools.findProducts("  vis ", context);

        assertThat(result.totalCount()).isEqualTo(15);
        assertThat(result.products()).hasSize(AssistantTools.MAX_PRODUCT_MATCHES)
                .extracting(ProductSearchResult.ProductMatch::id).startsWith(1L, 2L);
        assertThat(turn.sources()).containsExactly("Recherche de produits");
    }

    @Test
    void findProducts_withTooShortOrTooLongText_isRefusedWithoutSearching() {
        assertThatThrownBy(() -> tools.findProducts(" a ", context)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Le texte recherché doit contenir entre 2 et 50 caractères");
        assertThatThrownBy(() -> tools.findProducts("x".repeat(51), context))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tools.findSuppliers(null, context)).isInstanceOf(IllegalArgumentException.class);
        verify(productService, never()).findAll(any());
        verify(supplierService, never()).search(any());
    }

    @Test
    void findSuppliers_returnsAtMostTenSuppliersWithTheTotalCount() {
        List<SupplierResponse> twelve = IntStream.rangeClosed(1, 12)
                .mapToObj(id -> new SupplierResponse((long) id, "Fournisseur " + id, null, null, id)).toList();
        when(supplierService.search("four")).thenReturn(twelve);

        SupplierSearchResult result = tools.findSuppliers("four", context);

        assertThat(result.totalCount()).isEqualTo(12);
        assertThat(result.suppliers()).hasSize(AssistantTools.MAX_SUPPLIER_MATCHES).first()
                .isEqualTo(new SupplierSearchResult.SupplierMatch(1L, "Fournisseur 1", 1));
    }

    /** 25 produits à commander + 3 OK : les 3 OK sont écartés, 20 au plus dans l'ordre d'urgence, total 25. */
    @Test
    void getProductsToOrder_keepsUrgencyOrderAndReturnsAtMostTwenty() {
        List<ForecastResponse> forecasts = new ArrayList<>();
        List<ProposalPreview> previews = new ArrayList<>();
        for (long id = 1; id <= 28; id++) {
            ForecastStatus status = id <= 25 ? ForecastStatus.TO_ORDER : ForecastStatus.OK;
            forecasts.add(forecast(id, status));
            if (status != ForecastStatus.OK) {
                previews.add(preview(id, id % 2 == 0 ? 2L : 1L, 10));
            }
        }
        when(forecastService.findAll()).thenReturn(forecasts);
        when(orderProposalService.previewProposals()).thenReturn(previews);

        ProductsToOrderResult result = tools.getProductsToOrder(null, context);

        assertThat(result.totalCount()).isEqualTo(25);
        // Le total par statut porte sur les 25 produits, pas seulement sur les 20 renvoyés
        assertThat(result.toOrderCount()).isEqualTo(25);
        assertThat(result.products()).hasSize(ProductsToOrderFinder.MAX_PRODUCTS_TO_ORDER)
                .extracting(ProductsToOrderResult.ProductToOrder::productId)
                .containsExactlyElementsOf(idsFromOneTo(20));
        assertThat(result.products()).allSatisfy(product -> assertThat(product.status()).isEqualTo("à commander"));
    }

    @Test
    void getProductsToOrder_withSupplier_keepsOnlyItsProducts() {
        when(forecastService.findAll()).thenReturn(List.of(forecast(1L, ForecastStatus.CRITICAL),
                forecast(2L, ForecastStatus.OUT_OF_STOCK), forecast(3L, ForecastStatus.TO_ORDER)));
        when(orderProposalService.previewProposals()).thenReturn(List.of(
                preview(1L, 7L, 10), preview(2L, 8L, 4), preview(3L, 7L, 0)));

        ProductsToOrderResult result = tools.getProductsToOrder(7L, context);

        assertThat(result.totalCount()).isEqualTo(2);
        // Le produit en rupture appartient à un autre fournisseur : il n'est pas compté
        assertThat(result.outOfStockCount()).isZero();
        assertThat(result.criticalCount()).isEqualTo(1);
        assertThat(result.toOrderCount()).isEqualTo(1);
        assertThat(result.products()).extracting(ProductsToOrderResult.ProductToOrder::productId)
                .containsExactly(1L, 3L);
        assertThat(result.products()).extracting(ProductsToOrderResult.ProductToOrder::status)
                .containsExactly("critique", "à commander");
    }

    @Test
    void getRecentMovements_boundsTheRequestedNumber() {
        when(productService.findById(5L)).thenReturn(product(5));
        when(stockMovementService.search(any(), any(), anyInt(), anyInt()))
                .thenReturn(new PageResponse<>(List.of(), 0, 1, 0, 0));

        tools.getRecentMovements(5L, null, context);
        tools.getRecentMovements(5L, 50, context);
        tools.getRecentMovements(5L, 0, context);

        verify(stockMovementService).search(5L, null, 0, AssistantTools.DEFAULT_MOVEMENTS);
        verify(stockMovementService).search(5L, null, 0, AssistantTools.MAX_MOVEMENTS);
        verify(stockMovementService).search(5L, null, 0, 1);
    }

    @Test
    void getRecentMovements_withUnknownProduct_failsBeforeReadingMovements() {
        when(productService.findById(99L)).thenThrow(new ResourceNotFoundException("Produit introuvable (id 99)"));

        assertThatThrownBy(() -> tools.getRecentMovements(99L, null, context))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(stockMovementService, never()).search(any(), any(), anyInt(), anyInt());
    }

    /**
     * 25 bons attendus (dont 5 en retard en tête), 12 bons à approuver et 14 brouillons : 20, 10 et 10 au plus,
     * avec les totaux.
     */
    @Test
    void getOpenOrders_boundsAllListsAndCountsLateDays() {
        List<PurchaseOrderSummary> awaiting = IntStream.rangeClosed(1, 25)
                .mapToObj(id -> summary(id, PurchaseOrderStatus.VALIDATED, TODAY.plusDays(id - 6), id <= 5))
                .toList();
        // Soumis à 23 h 30 UTC le 29 = 0 h 30 le 30 à Bruxelles
        List<PurchaseOrderSummary> pendingApproval = IntStream.rangeClosed(200, 209)
                .mapToObj(id -> summary(id, PurchaseOrderStatus.PENDING_APPROVAL, null, false,
                        Instant.parse("2026-11-29T23:30:00Z"))).toList();
        List<PurchaseOrderSummary> drafts = IntStream.rangeClosed(100, 109)
                .mapToObj(id -> summary(id, PurchaseOrderStatus.DRAFT, null, false)).toList();
        when(purchaseOrderService.findAwaitingDelivery()).thenReturn(awaiting);
        when(purchaseOrderService.findPendingApproval(AssistantTools.MAX_PENDING_APPROVAL_ORDERS))
                .thenReturn(new PageResponse<>(pendingApproval, 0, 10, 12, 2));
        when(purchaseOrderService.search(PurchaseOrderStatus.DRAFT, null, 0, AssistantTools.MAX_DRAFT_ORDERS))
                .thenReturn(new PageResponse<>(drafts, 0, 10, 14, 2));

        OpenOrders result = tools.getOpenOrders(context);

        assertThat(result.awaitingCount()).isEqualTo(25);
        assertThat(result.lateCount()).isEqualTo(5);
        assertThat(result.awaiting()).hasSize(AssistantTools.MAX_AWAITING_ORDERS);
        // Bon n° 1 : livraison prévue il y a 5 jours
        assertThat(result.awaiting().getFirst()).satisfies(order -> {
            assertThat(order.daysLate()).isEqualTo(5);
            assertThat(order.expectedDeliveryDate()).isEqualTo("2026-11-25");
            assertThat(order.status()).isEqualTo("validé");
        });
        assertThat(result.awaiting().get(5).daysLate()).isZero();
        assertThat(result.pendingApprovalCount()).isEqualTo(12);
        assertThat(result.pendingApproval()).hasSize(10).allSatisfy(order -> {
            assertThat(order.status()).isEqualTo("à approuver");
            assertThat(order.submittedAt()).isEqualTo("2026-11-30");
            assertThat(order.expectedDeliveryDate()).isNull();
        });
        assertThat(result.draftCount()).isEqualTo(14);
        assertThat(result.drafts()).hasSize(10)
                .allSatisfy(draft -> assertThat(draft.expectedDeliveryDate()).isNull());
    }

    /** 35 lignes : 30 au plus, lineCount donne le total ; dates du jour dans le fuseau de l'atelier. */
    @Test
    void getOrderDetail_boundsLinesAndUsesTheWorkshopTimeZone() {
        when(purchaseOrderService.findByReference("bc-2026-0001")).thenReturn(orderWith35Lines());

        OrderDetail result = tools.getOrderDetail("bc-2026-0001", context);

        assertThat(result.lineCount()).isEqualTo(35);
        assertThat(result.lines()).hasSize(AssistantTools.MAX_ORDER_LINES);
        assertThat(result.createdAt()).isEqualTo("2026-11-30");
        assertThat(result.validatedAt()).isEqualTo("2026-11-30");
        assertThat(result.submittedAt()).isEqualTo("2026-11-29");
        assertThat(result.approvalRequired()).isTrue();
        assertThat(result.rejectionReason()).isEqualTo("Trop de panneaux pour ce projet");
        assertThat(result.expectedDeliveryDate()).isEqualTo("2026-12-02");
        assertThat(result.status()).isEqualTo("partiellement reçu");
        assertThat(result.lines().getFirst().remainingQuantity()).isEqualTo(6);
    }

    // ---------- Détail d'un produit ----------

    @Test
    void getProductDetail_comparesRecentAndAverageConsumption() {
        when(productService.findById(1L)).thenReturn(product(1));
        when(forecastService.calculateFor(1L)).thenReturn(exactForecast(1L, 4,
                new Forecast(1.5, 3.0, 2.6667, TODAY.plusDays(2), ForecastStatus.CRITICAL, true)));
        when(orderProposalService.previewProposals()).thenReturn(List.of(preview(1L, 1L, 25)));
        when(purchaseOrderService.quantityOnOrder(1L)).thenReturn(10L);

        ProductDetail detail = tools.getProductDetail(1L, context);

        assertThat(detail.recentVsAverageRatio()).isEqualTo(2.0);
        assertThat(detail.unusualConsumption()).isTrue();
        assertThat(detail.status()).isEqualTo("critique");
        assertThat(detail.estimatedStockoutDate()).isEqualTo("2026-12-02");
        assertThat(detail.quantityOnOrder()).isEqualTo(10);
        assertThat(detail.proposedQuantity()).isEqualTo(25);
        assertThat(detail.proposalJustification()).isEqualTo("Justification 1");
    }

    /** Produit OK sans consommation : ni ratio (division par zéro évitée), ni quantité proposée. */
    @Test
    void getProductDetail_withoutConsumptionNorProposal_leavesRatioAndProposalEmpty() {
        when(productService.findById(2L)).thenReturn(product(2));
        when(forecastService.calculateFor(2L)).thenReturn(exactForecast(2L, 6,
                new Forecast(0, 0, null, null, ForecastStatus.OK, false)));
        when(orderProposalService.previewProposals()).thenReturn(List.of());

        ProductDetail detail = tools.getProductDetail(2L, context);

        assertThat(detail.recentVsAverageRatio()).isNull();
        assertThat(detail.daysUntilStockout()).isNull();
        assertThat(detail.estimatedStockoutDate()).isNull();
        assertThat(detail.proposedQuantity()).isNull();
        assertThat(detail.proposalJustification()).isNull();
        assertThat(detail.status()).isEqualTo("OK");
    }

    /**
     * Le ratio part des consommations EXACTES, comme la règle « consommation inhabituelle » : 0,5 ÷ (10/30) = 1,5.
     * Calculé sur les valeurs affichées (0,5 ÷ 0,33), il vaudrait 1,52 et laisserait croire à une situation
     * inhabituelle (> 1,5) que Prévistock ne signale pas.
     */
    @Test
    void getProductDetail_computesTheRatioOnExactConsumptionsThenRoundsIt() {
        when(productService.findById(1L)).thenReturn(product(1));
        when(forecastService.calculateFor(1L)).thenReturn(exactForecast(1L, 40,
                new Forecast(10.0 / 30, 0.5, 120.0, TODAY.plusDays(120), ForecastStatus.OK, false)));
        when(orderProposalService.previewProposals()).thenReturn(List.of());

        ProductDetail detail = tools.getProductDetail(1L, context);

        assertThat(detail.recentVsAverageRatio()).isEqualTo(1.5);
        assertThat(detail.unusualConsumption()).isFalse();
        // Les consommations, elles, restent arrondies pour l'affichage
        assertThat(detail.averageDailyConsumption()).isEqualTo(0.33);
        assertThat(detail.recentDailyConsumption()).isEqualTo(0.5);
    }

    /** Prévision brute d'un produit de test (fournisseur ElectroComposants, délai 10 jours, seuil 10). */
    private static ProductForecast exactForecast(long id, int stock, Forecast forecast) {
        Product entity = new Product("SKU-" + id, "Produit " + id, "pièce", 10, 5, new BigDecimal("7.90"),
                VatRate.STANDARD, 10, new Supplier("ElectroComposants", null, null, 10));
        ReflectionTestUtils.setField(entity, "id", id);
        ReflectionTestUtils.setField(entity, "currentStock", stock);
        return new ProductForecast(entity, forecast);
    }

    // ---------- Seule écriture ----------

    @Test
    void prepareDraftOrder_withNothingToOrder_saysSoAndRecordsNoDraft() {
        when(supplierService.findById(3L)).thenReturn(new SupplierResponse(3L, "Visserie Express", null, null, 2));
        when(orderProposalService.generateProposalsForSupplier(3L, "magasinier"))
                .thenReturn(new ProposalResponse(List.of(), 0));

        DraftPreparation result = tools.prepareDraftOrder(3L, context);

        assertThat(result).isEqualTo(new DraftPreparation(false, null, "Visserie Express", 0, 0, null, List.of(),
                "Aucun produit de ce fournisseur n'est à commander"));
        assertThat(turn.draftOrders()).isEmpty();
        assertThat(turn.sources()).containsExactly("Préparation d'un brouillon");
    }

    /** L'auteur du brouillon est l'utilisateur du toolContext, jamais une valeur choisie par le modèle. */
    @Test
    void prepareDraftOrder_recordsTheDraftForTheConnectedUser() {
        PurchaseOrderSummary draft = summary(42, PurchaseOrderStatus.DRAFT, null, false);
        when(supplierService.findById(3L)).thenReturn(new SupplierResponse(3L, "Visserie Express", null, null, 2));
        when(orderProposalService.generateProposalsForSupplier(3L, "magasinier"))
                .thenReturn(new ProposalResponse(List.of(draft), 2));
        when(purchaseOrderService.findById(draft.id())).thenReturn(orderWith35Lines());

        DraftPreparation result = tools.prepareDraftOrder(3L, context);

        assertThat(result.prepared()).isTrue();
        assertThat(result.reference()).isEqualTo("BC-2026-0042");
        assertThat(result.addedLineCount()).isEqualTo(2);
        assertThat(result.lineCount()).isEqualTo(draft.lineCount());
        assertThat(result.lines()).hasSize(AssistantTools.MAX_ORDER_LINES)
                .startsWith(new DraftLine("SKU-1", "Produit 1", "pièce", 10));
        assertThat(result.message()).isEqualTo(AssistantTools.DRAFT_READY)
                .contains("vérifié puis validé", "au-delà du seuil d'approbation, il est soumis à un responsable");
        assertThat(turn.draftOrders()).containsExactly(draft);
    }

    @Test
    void prepareDraftOrder_withUnknownSupplier_writesNothing() {
        when(supplierService.findById(99L)).thenThrow(new ResourceNotFoundException("Fournisseur introuvable (id 99)"));

        assertThatThrownBy(() -> tools.prepareDraftOrder(99L, context)).isInstanceOf(ResourceNotFoundException.class);
        verify(orderProposalService, never()).generateProposalsForSupplier(any(), any());
    }

    @Test
    void statusLabels_areFrench() {
        assertThat(Arrays.stream(ForecastStatus.values()).map(StatusLabels::of))
                .containsExactly("rupture", "critique", "à commander", "OK");
        assertThat(Arrays.stream(PurchaseOrderStatus.values()).map(StatusLabels::of))
                .containsExactly("brouillon", "à approuver", "validé", "partiellement reçu", "reçu", "annulé", "soldé");
    }

    // ---------- Données ----------

    private static List<Long> idsFromOneTo(long last) {
        return LongStream.rangeClosed(1, last).boxed().toList();
    }

    /** Bon de 35 lignes, de 10 pièces chacune. 23 h 30 UTC le 29 = 0 h 30 le 30 à Bruxelles. */
    private static PurchaseOrderDetail orderWith35Lines() {
        List<PurchaseOrderLineResponse> lines = IntStream.rangeClosed(1, 35)
                .mapToObj(id -> new PurchaseOrderLineResponse((long) id, (long) id, "SKU-" + id, "Produit " + id,
                        "pièce", 1, 10, 4, 6, new BigDecimal("1.50"), 21, new BigDecimal("15.00"), null))
                .toList();
        return new PurchaseOrderDetail(1L, "BC-2026-0001", 3L, "Visserie Express",
                PurchaseOrderStatus.PARTIALLY_RECEIVED, Instant.parse("2026-11-29T23:30:00Z"),
                Instant.parse("2026-11-29T23:30:00Z"), TODAY.plusDays(2), false, 35, new BigDecimal("525.00"),
                Instant.parse("2026-11-28T23:30:00Z"), "Marc Magasinier", null, 2, "Marc Magasinier",
                "Rita Responsable", Instant.parse("2026-11-28T10:00:00Z"), "Rita Responsable",
                "Trop de panneaux pour ce projet", true, new BigDecimal("500.00"), lines);
    }

    private static ProductResponse product(int id) {
        return new ProductResponse((long) id, "SKU-" + id, "Produit " + id, "pièce", 5, 10, 5,
                new BigDecimal("7.90"), 21, 10, 1L, "ElectroComposants", true);
    }

    private static ForecastResponse forecast(long id, ForecastStatus status) {
        return new ForecastResponse(id, "SKU-" + id, "Produit " + id, "pièce", 5, 10, "Fournisseur", 4,
                1.0, 1.0, 5.0, TODAY.plusDays(5), status, false);
    }

    private static ProposalPreview preview(long productId, long supplierId, int proposedQuantity) {
        return new ProposalPreview(productId, "SKU-" + productId, "Produit " + productId, "pièce", supplierId,
                "Fournisseur " + supplierId, 0, proposedQuantity, "Justification " + productId, false);
    }

    private static PurchaseOrderSummary summary(int id, PurchaseOrderStatus status, LocalDate expected, boolean late) {
        return summary(id, status, expected, late, null);
    }

    private static PurchaseOrderSummary summary(int id, PurchaseOrderStatus status, LocalDate expected, boolean late,
                                                Instant submittedAt) {
        return new PurchaseOrderSummary((long) id, "BC-2026-%04d".formatted(id), 3L, "Visserie Express", status,
                Instant.parse("2026-11-20T09:00:00Z"), null, expected, late, 2, new BigDecimal("12.00"), submittedAt);
    }
}
