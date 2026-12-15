package be.makerhub.ai.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import be.makerhub.IntegrationTest;
import be.makerhub.ai.AssistantTurn;
import be.makerhub.ai.tool.DraftPreparation.DraftLine;
import be.makerhub.ai.tool.ProductsToOrderResult.ProductToOrder;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.dashboard.DashboardService;
import be.makerhub.dashboard.dto.DashboardCounters;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.order.OrderProposalService;
import be.makerhub.order.ProposalPreview;
import be.makerhub.order.PurchaseOrderApprovalService;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.ProductService;
import be.makerhub.product.dto.ProductResponse;
import be.makerhub.stock.StockMovementService;
import be.makerhub.stock.dto.StockMovementResponse;
import be.makerhub.supplier.SupplierService;
import be.makerhub.supplier.dto.SupplierResponse;
import be.makerhub.user.Role;

/**
 * Les 9 outils appelés directement (avec un ToolContext) sur les données de démo : leurs valeurs doivent être
 * EXACTEMENT celles des services (pages Prévisions, Produits, Mouvements, Bons de commande). Les attendus sont
 * relus dans les services : aucun nombre écrit en dur, le test ne dépend pas du jour d'exécution.
 */
class AssistantToolsIntegrationTest extends IntegrationTest {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @Autowired
    private AssistantTools tools;
    @Autowired
    private DashboardService dashboardService;
    @Autowired
    private ProductService productService;
    @Autowired
    private SupplierService supplierService;
    @Autowired
    private ForecastService forecastService;
    @Autowired
    private OrderProposalService orderProposalService;
    @Autowired
    private PurchaseOrderService purchaseOrderService;
    @Autowired
    private PurchaseOrderApprovalService purchaseOrderApprovalService;
    @Autowired
    private StockMovementService stockMovementService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private Clock clock;

    private AssistantTurn turn;
    private ToolContext context;

    @BeforeEach
    void setUp() {
        turn = new AssistantTurn(MAGASINIER, Role.MAGASINIER);
        context = new ToolContext(Map.of(AssistantTurn.CONTEXT_KEY, turn));
    }

    // ---------- 1. Vue d'ensemble ----------

    @Test
    void getStockOverview_returnsTheDashboardCounters() {
        // Mêmes compteurs que le tableau de bord du rôle connecté (notifications non lues visibles par lui)
        DashboardCounters counters = dashboardService.getDashboard(Role.MAGASINIER).counters();

        assertThat(tools.getStockOverview(context)).isEqualTo(new StockOverview(counters.outOfStock(),
                counters.critical(), counters.toOrder(), counters.draftOrders(), counters.pendingApprovalOrders(),
                counters.ordersAwaitingDelivery(), counters.lateDeliveries(), counters.unreadNotifications()));
        assertThat(turn.sources()).containsExactly("Vue d'ensemble du stock");
    }

    // ---------- 2. et 3. Recherches ----------

    /** « mm » figure dans plus de 10 noms du catalogue : liste bornée à 10, totalCount exact. */
    @Test
    void findProducts_returnsTheFirstTenMatchesAndTheExactTotal() {
        List<ProductResponse> expected = productService.findAll("mm");
        assertThat(expected).as("données de démo : plus de 10 produits en « mm »").hasSizeGreaterThan(10);

        ProductSearchResult result = tools.findProducts("MM", context);

        assertThat(result.totalCount()).isEqualTo(expected.size());
        assertThat(result.products()).containsExactlyElementsOf(expected.stream().limit(10)
                .map(product -> new ProductSearchResult.ProductMatch(product.id(), product.sku(), product.name(),
                        product.unit(), product.currentStock(), product.minThreshold(), product.supplierName()))
                .toList());
    }

    @Test
    void findProducts_findsBySkuIgnoringCase() {
        ProductSearchResult result = tools.findProducts("ele-esp32", context);

        assertThat(result.totalCount()).isEqualTo(1);
        assertThat(result.products().getFirst().sku()).isEqualTo("ELE-ESP32");
    }

    @Test
    void findSuppliers_returnsTheSuppliersOfTheService() {
        List<SupplierResponse> expected = supplierService.search("benelux");

        SupplierSearchResult result = tools.findSuppliers("BENELUX", context);

        assertThat(result.totalCount()).isEqualTo(expected.size()).isEqualTo(1);
        assertThat(result.suppliers()).containsExactly(new SupplierSearchResult.SupplierMatch(
                expected.getFirst().id(), "Filaments Benelux", expected.getFirst().leadTimeDays()));
        assertThat(turn.sources()).containsExactly("Recherche de fournisseurs");
    }

    // ---------- 4. Produits à commander ----------

    /** Mêmes produits, même ordre d'urgence et mêmes valeurs arrondies que la page Prévisions ; quantités de l'aperçu. */
    @Test
    void getProductsToOrder_matchesForecastsAndProposalPreview() {
        List<ForecastResponse> notOk = forecastService.findAll().stream()
                .filter(forecast -> forecast.status() != ForecastStatus.OK).toList();
        Map<Long, ProposalPreview> previews = previewsByProduct();
        assertThat(notOk).as("données de démo : produits à commander").isNotEmpty();

        ProductsToOrderResult result = tools.getProductsToOrder(null, context);

        assertThat(result.totalCount()).isEqualTo(notOk.size());
        assertThat(result.products()).hasSize(Math.min(notOk.size(), ProductsToOrderFinder.MAX_PRODUCTS_TO_ORDER));
        for (int index = 0; index < result.products().size(); index++) {
            ProductToOrder product = result.products().get(index);
            ForecastResponse forecast = notOk.get(index);
            ProposalPreview preview = previews.get(forecast.productId());
            assertThat(product).isEqualTo(new ProductToOrder(forecast.productId(), forecast.sku(), forecast.name(),
                    forecast.unit(), StatusLabels.of(forecast.status()), forecast.currentStock(),
                    forecast.minThreshold(), forecast.averageDailyConsumption(), forecast.daysUntilStockout(),
                    isoDate(forecast.estimatedStockoutDate()), preview.supplierId(), preview.supplierName(),
                    forecast.leadTimeDays(), preview.quantityOnOrder(), preview.proposedQuantity(),
                    preview.alreadyInDraft(), forecast.unusualConsumption()));
        }
        assertThat(turn.sources()).containsExactly("Produits à commander");
    }

    @Test
    void getProductsToOrder_forOneSupplier_keepsOnlyItsProducts() {
        long supplierId = supplierId("Filaments Benelux");

        ProductsToOrderResult result = tools.getProductsToOrder(supplierId, context);

        long expected = tools.getProductsToOrder(null, context).products().stream()
                .filter(product -> product.supplierId() == supplierId).count();
        assertThat(result.totalCount()).isEqualTo(expected).isPositive();
        assertThat(result.products()).allSatisfy(product -> {
            assertThat(product.supplierId()).isEqualTo(supplierId);
            assertThat(product.supplierName()).isEqualTo("Filaments Benelux");
        });
        // Le TPU rouge, en rupture, est le plus urgent de ce fournisseur
        assertThat(result.products().getFirst()).satisfies(product -> {
            assertThat(product.sku()).isEqualTo("FIL-TPU-RED");
            assertThat(product.status()).isEqualTo("rupture");
        });
    }

    // ---------- 5. Détail d'un produit ----------

    @Test
    void getProductDetail_matchesProductForecastOrdersAndProposal() {
        long productId = productId("ELE-ESP32");
        ProductResponse product = productService.findById(productId);
        ForecastResponse forecast = forecastService.findByProductId(productId);
        ProposalPreview preview = previewsByProduct().get(productId);

        ProductDetail detail = tools.getProductDetail(productId, context);

        assertThat(detail.id()).isEqualTo(productId);
        assertThat(detail.sku()).isEqualTo("ELE-ESP32");
        assertThat(detail.currentStock()).isEqualTo(product.currentStock());
        assertThat(detail.minThreshold()).isEqualTo(product.minThreshold());
        assertThat(detail.packSize()).isEqualTo(product.packSize());
        assertThat(detail.unitPrice()).isEqualByComparingTo(product.unitPrice());
        assertThat(detail.supplierName()).isEqualTo(product.supplierName());
        assertThat(detail.leadTimeDays()).isEqualTo(forecast.leadTimeDays());
        assertThat(detail.status()).isEqualTo(StatusLabels.of(forecast.status())).isEqualTo("critique");
        assertThat(detail.averageDailyConsumption()).isEqualTo(forecast.averageDailyConsumption());
        assertThat(detail.recentDailyConsumption()).isEqualTo(forecast.recentDailyConsumption());
        assertThat(detail.unusualConsumption()).isEqualTo(forecast.unusualConsumption());
        assertThat(detail.daysUntilStockout()).isEqualTo(forecast.daysUntilStockout());
        assertThat(detail.estimatedStockoutDate()).isEqualTo(isoDate(forecast.estimatedStockoutDate()));
        assertThat(detail.quantityOnOrder()).isEqualTo(purchaseOrderService.quantityOnOrder(productId))
                .isEqualTo(preview.quantityOnOrder());
        assertThat(detail.proposedQuantity()).isEqualTo(preview.proposedQuantity());
        assertThat(detail.proposalJustification()).isEqualTo(preview.justification()).startsWith("Consommation moyenne");
        assertThat(turn.sources()).containsExactly("Détail d'un produit");
    }

    /** Produit OK : pas de proposition, donc ni quantité ni justification. */
    @Test
    void getProductDetail_ofAProductThatIsOk_hasNoProposal() {
        ForecastResponse ok = forecastService.findAll().stream()
                .filter(forecast -> forecast.status() == ForecastStatus.OK)
                .findFirst().orElseThrow();

        ProductDetail detail = tools.getProductDetail(ok.productId(), context);

        assertThat(detail.status()).isEqualTo("OK");
        assertThat(detail.proposedQuantity()).isNull();
        assertThat(detail.proposalJustification()).isNull();
    }

    @Test
    void getProductDetail_withUnknownId_throwsNotFound() {
        long unknown = jdbcTemplate.queryForObject("SELECT max(id) + 1000 FROM products", Long.class);

        assertThatThrownBy(() -> tools.getProductDetail(unknown, context))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Produit introuvable (id " + unknown + ")");
    }

    // ---------- 6. Mouvements ----------

    /** Du plus récent au plus ancien, heure locale de l'atelier, types en français, motif tel quel. */
    @Test
    void getRecentMovements_matchesTheMovementHistory() {
        long productId = productId("CON-MDF-3MM");
        List<StockMovementResponse> expected = stockMovementService.search(productId, null, 0, 5).content();

        MovementHistory history = tools.getRecentMovements(productId, 5, context);

        assertThat(history.productName()).isEqualTo(productService.findById(productId).name());
        assertThat(history.unit()).isEqualTo("pièce");
        assertThat(history.movements()).containsExactlyElementsOf(expected.stream()
                .map(movement -> new MovementHistory.MovementEntry(
                        DATE_TIME.format(movement.createdAt().atZone(clock.getZone())),
                        movement.type().name().equals("IN") ? "entrée" : "sortie",
                        movement.quantity(), movement.stockAfter(), movement.reason()))
                .toList());
        assertThat(history.movements()).hasSize(5);
    }

    @Test
    void getRecentMovements_returnsTenByDefaultAndTwentyAtMost() {
        long productId = productId("VIS-M3-10");

        assertThat(tools.getRecentMovements(productId, null, context).movements()).hasSize(10);
        assertThat(tools.getRecentMovements(productId, 500, context).movements()).hasSize(20);
    }

    // ---------- 7. et 8. Bons de commande ----------

    @Test
    void getOpenOrders_matchesOrdersAwaitingDeliveryAndDrafts() {
        // Un brouillon, pour que la liste des brouillons ne soit pas vide
        PurchaseOrderDetail draft = purchaseOrderService.create(supplierId("Visserie Express"), MAGASINIER);
        List<PurchaseOrderSummary> awaiting = purchaseOrderService.findAwaitingDelivery();
        LocalDate today = LocalDate.now(clock);

        OpenOrders result = tools.getOpenOrders(context);

        assertThat(result.awaitingCount()).isEqualTo(awaiting.size());
        assertThat(result.lateCount()).isEqualTo(awaiting.stream().filter(PurchaseOrderSummary::late).count())
                .as("données de démo : au moins une livraison en retard").isPositive();
        assertThat(result.awaiting()).hasSize(Math.min(awaiting.size(), AssistantTools.MAX_AWAITING_ORDERS));
        for (int index = 0; index < result.awaiting().size(); index++) {
            PurchaseOrderSummary order = awaiting.get(index);
            assertThat(result.awaiting().get(index)).isEqualTo(new OpenOrders.OpenOrder(order.reference(),
                    order.supplierName(), StatusLabels.of(order.status()), order.expectedDeliveryDate().toString(),
                    order.late(), order.late() ? ChronoUnit.DAYS.between(order.expectedDeliveryDate(), today) : 0,
                    order.lineCount(), order.totalAmount(), null));
        }
        // Données de démo : un bon soumis attend l'approbation d'un responsable
        assertThat(result.pendingApprovalCount()).isEqualTo(purchaseOrderService.countPendingApproval()).isPositive();
        assertThat(result.pendingApproval()).isNotEmpty().allSatisfy(order -> {
            assertThat(order.status()).isEqualTo("à approuver");
            assertThat(order.submittedAt()).isNotNull();
        });
        assertThat(result.draftCount()).isEqualTo(purchaseOrderService.countDrafts()).isPositive();
        assertThat(result.drafts()).extracting(OpenOrders.OpenOrder::reference).contains(draft.reference());
        assertThat(result.drafts()).allSatisfy(order -> assertThat(order.status()).isEqualTo("brouillon"));
    }

    /** Référence citée en minuscules par l'utilisateur : même bon, mêmes lignes, justifications conservées. */
    @Test
    void getOrderDetail_matchesTheOrderFoundByReference() {
        PurchaseOrderSummary late = purchaseOrderService.findAwaitingDelivery().stream()
                .filter(PurchaseOrderSummary::late).findFirst().orElseThrow();
        PurchaseOrderDetail expected = purchaseOrderService.findById(late.id());

        OrderDetail detail = tools.getOrderDetail(" " + late.reference().toLowerCase() + " ", context);

        assertThat(detail.reference()).isEqualTo(expected.reference());
        assertThat(detail.status()).isEqualTo(StatusLabels.of(expected.status()));
        assertThat(detail.supplierName()).isEqualTo(expected.supplierName());
        assertThat(detail.late()).isTrue();
        assertThat(detail.expectedDeliveryDate()).isEqualTo(expected.expectedDeliveryDate().toString());
        assertThat(detail.validatedAt())
                .isEqualTo(LocalDate.ofInstant(expected.validatedAt(), clock.getZone()).toString());
        assertThat(detail.totalAmount()).isEqualByComparingTo(expected.totalAmount());
        assertThat(detail.lineCount()).isEqualTo(expected.lineCount());
        assertThat(detail.lines()).containsExactlyElementsOf(expected.lines().stream()
                .limit(AssistantTools.MAX_ORDER_LINES)
                .map(line -> new OrderDetail.OrderLine(line.sku(), line.name(), line.unit(), line.quantityOrdered(),
                        line.quantityReceived(), line.remainingQuantity(), line.unitPrice(), line.lineTotal(),
                        line.justification()))
                .toList());
    }

    /** Seed : le bon de démo à approuver (Matériaux Laser Wallonie, 569,00 €) figure dans la liste, avec son total. */
    @Test
    void getOpenOrders_listsTheDemoPendingOrderWithItsTotal() {
        PurchaseOrderSummary demo = purchaseOrderService
                .search(PurchaseOrderStatus.PENDING_APPROVAL, "Matériaux Laser Wallonie", 0, 1).content().getFirst();

        OpenOrders result = tools.getOpenOrders(context);

        OpenOrders.OpenOrder pending = result.pendingApproval().stream()
                .filter(order -> order.reference().equals(demo.reference()))
                .findFirst().orElseThrow(() -> new AssertionError("Bon de démo absent de getOpenOrders"));
        assertThat(pending.supplierName()).isEqualTo("Matériaux Laser Wallonie");
        assertThat(pending.status()).isEqualTo("à approuver");
        assertThat(pending.totalAmount()).isEqualByComparingTo("569.00");
        assertThat(pending.lineCount()).isEqualTo(2);
        assertThat(pending.expectedDeliveryDate()).isNull();
        assertThat(pending.late()).isFalse();
        assertThat(pending.submittedAt())
                .isEqualTo(LocalDate.ofInstant(demo.submittedAt(), clock.getZone()).toString());
        assertThat(result.pendingApproval()).hasSizeLessThanOrEqualTo(AssistantTools.MAX_PENDING_APPROVAL_ORDERS);
        // Un bon à approuver n'est ni attendu ni brouillon
        assertThat(result.awaiting()).extracting(OpenOrders.OpenOrder::reference).doesNotContain(demo.reference());
        assertThat(result.drafts()).extracting(OpenOrders.OpenOrder::reference).doesNotContain(demo.reference());
    }

    /** Bon refusé : l'assistant donne le motif (une donnée), la date de soumission et le besoin d'approbation. */
    @Test
    void getOrderDetail_givesTheRejectionReasonOfARejectedOrder() {
        PurchaseOrderSummary demo = purchaseOrderService
                .search(PurchaseOrderStatus.PENDING_APPROVAL, "Matériaux Laser Wallonie", 0, 1).content().getFirst();
        purchaseOrderApprovalService.reject(demo.id(), RESPONSABLE, "150 panneaux, c'est trop pour ce projet");

        OrderDetail detail = tools.getOrderDetail(demo.reference(), context);

        assertThat(detail.status()).isEqualTo("brouillon");
        assertThat(detail.rejectionReason()).isEqualTo("150 panneaux, c'est trop pour ce projet");
        assertThat(detail.approvalRequired()).isTrue();
        assertThat(detail.submittedAt()).isEqualTo(LocalDate.ofInstant(demo.submittedAt(), clock.getZone()).toString());
        assertThat(detail.validatedAt()).isNull();
        assertThat(detail.totalAmount()).isEqualByComparingTo("569.00");
    }

    /** Un bon jamais soumis ni refusé : ni date de soumission ni motif. */
    @Test
    void getOrderDetail_ofANeverSubmittedDraft_hasNoSubmissionNorReason() {
        PurchaseOrderDetail draft = purchaseOrderService.create(supplierId("Visserie Express"), MAGASINIER);

        OrderDetail detail = tools.getOrderDetail(draft.reference(), context);

        assertThat(detail.submittedAt()).isNull();
        assertThat(detail.rejectionReason()).isNull();
        assertThat(detail.approvalRequired()).isFalse();
    }

    @Test
    void getOrderDetail_withUnknownReference_throwsNotFound() {
        assertThatThrownBy(() -> tools.getOrderDetail("BC-1999-9999", context))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Bon de commande introuvable (référence BC-1999-9999)");
    }

    // ---------- 9. Seule écriture ----------

    /** Brouillon avec UNIQUEMENT les produits du fournisseur, aux quantités du moteur de propositions, jamais validé. */
    @Test
    void prepareDraftOrder_createsADraftOfThatSupplierWithTheProposedQuantities() {
        long supplierId = supplierId("Filaments Benelux");
        Map<Long, ProposalPreview> expected = previewsByProduct().values().stream()
                .filter(preview -> preview.supplierId() == supplierId)
                .filter(preview -> preview.proposedQuantity() > 0 && !preview.alreadyInDraft())
                .collect(Collectors.toMap(ProposalPreview::productId, Function.identity()));

        DraftPreparation result = tools.prepareDraftOrder(supplierId, context);

        assertThat(result.prepared()).isTrue();
        assertThat(result.supplierName()).isEqualTo("Filaments Benelux");
        assertThat(result.addedLineCount()).isEqualTo(expected.size()).isEqualTo(result.lineCount());
        PurchaseOrderSummary draft = turn.draftOrders().getFirst();
        assertThat(draft.reference()).isEqualTo(result.reference());
        assertThat(result.totalAmount()).isEqualByComparingTo(draft.totalAmount());
        PurchaseOrderDetail detail = purchaseOrderService.findById(draft.id());
        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.DRAFT);
        assertThat(detail.validatedAt()).isNull();
        assertThat(detail.supplierId()).isEqualTo(supplierId);
        assertThat(detail.createdByName()).isEqualTo("Marc Magasinier");
        assertThat(detail.lines()).hasSize(expected.size()).allSatisfy(line -> {
            ProposalPreview preview = expected.get(line.productId());
            assertThat(preview).as("produit %s attendu", line.sku()).isNotNull();
            assertThat(line.quantityOrdered()).isEqualTo(preview.proposedQuantity());
            assertThat(line.justification()).isEqualTo(preview.justification());
        });
        // Le modèle reçoit les lignes du brouillon : il peut citer chaque quantité sans l'inventer
        assertThat(result.lines()).containsExactlyElementsOf(detail.lines().stream()
                .map(line -> new DraftLine(line.sku(), line.name(), line.unit(), line.quantityOrdered())).toList());
        assertThat(turn.sources()).containsExactly("Préparation d'un brouillon");
    }

    /** Le brouillon existant du fournisseur est complété ; un produit déjà présent n'est pas ajouté deux fois. */
    @Test
    void prepareDraftOrder_completesTheExistingDraftWithoutDuplicatingAProduct() {
        long supplierId = supplierId("Filaments Benelux");
        long tpu = productId("FIL-TPU-RED");
        PurchaseOrderDetail existing = purchaseOrderService.create(supplierId, MAGASINIER);
        purchaseOrderService.addLine(existing.id(), tpu, 2);
        int expectedAdded = (int) previewsByProduct().values().stream()
                .filter(preview -> preview.supplierId() == supplierId)
                .filter(preview -> preview.proposedQuantity() > 0 && !preview.alreadyInDraft())
                .count();

        DraftPreparation result = tools.prepareDraftOrder(supplierId, context);

        assertThat(result.reference()).isEqualTo(existing.reference());
        assertThat(result.addedLineCount()).isEqualTo(expectedAdded);
        PurchaseOrderDetail detail = purchaseOrderService.findById(existing.id());
        assertThat(detail.lines()).filteredOn(line -> line.productId() == tpu).singleElement()
                .satisfies(line -> assertThat(line.quantityOrdered()).isEqualTo(2));
        assertThat(result.lineCount()).isEqualTo(detail.lineCount()).isEqualTo(expectedAdded + 1);
        // Toutes les lignes du brouillon, y compris celle saisie à la main avant la préparation
        assertThat(result.lines()).hasSize(expectedAdded + 1)
                .filteredOn(line -> line.sku().equals("FIL-TPU-RED")).singleElement()
                .satisfies(line -> assertThat(line.quantity()).isEqualTo(2));
        assertThat(draftCountOf(supplierId)).isEqualTo(1);
    }

    /** Deuxième demande pour le même fournisseur : tout est déjà en brouillon, rien n'est créé. */
    @Test
    void prepareDraftOrder_twice_createsNothingTheSecondTime() {
        long supplierId = supplierId("Filaments Benelux");
        DraftPreparation first = tools.prepareDraftOrder(supplierId, context);

        DraftPreparation second = tools.prepareDraftOrder(supplierId, context);

        assertThat(first.prepared()).isTrue();
        assertThat(second.prepared()).isFalse();
        assertThat(second.message()).isEqualTo("Aucun produit de ce fournisseur n'est à commander");
        assertThat(draftCountOf(supplierId)).isEqualTo(1);
        assertThat(turn.draftOrders()).hasSize(1);
    }

    @Test
    void prepareDraftOrder_withUnknownSupplier_throwsNotFoundAndWritesNothing() {
        long unknown = jdbcTemplate.queryForObject("SELECT max(id) + 1000 FROM suppliers", Long.class);
        long ordersBefore = purchaseOrderService.countDrafts();

        assertThatThrownBy(() -> tools.prepareDraftOrder(unknown, context))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Fournisseur introuvable (id " + unknown + ")");
        assertThat(purchaseOrderService.countDrafts()).isEqualTo(ordersBefore);
        assertThat(turn.draftOrders()).isEmpty();
    }

    // ---------- Outils ----------

    private Map<Long, ProposalPreview> previewsByProduct() {
        return orderProposalService.previewProposals().stream()
                .collect(Collectors.toMap(ProposalPreview::productId, Function.identity()));
    }

    private long supplierId(String name) {
        return supplierService.search(name).stream().filter(supplier -> supplier.name().equals(name))
                .findFirst().orElseThrow().id();
    }

    private long productId(String sku) {
        return productService.findAll(sku).stream().filter(product -> product.sku().equals(sku))
                .findFirst().orElseThrow().id();
    }

    private int draftCountOf(long supplierId) {
        entityManager.flush();
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM purchase_orders WHERE status = 'DRAFT' AND supplier_id = ?", Integer.class,
                supplierId);
    }

    private static String isoDate(LocalDate date) {
        return Optional.ofNullable(date).map(LocalDate::toString).orElse(null);
    }
}
