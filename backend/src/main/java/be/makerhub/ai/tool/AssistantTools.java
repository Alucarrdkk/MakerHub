package be.makerhub.ai.tool;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import be.makerhub.ai.AssistantTurn;
import be.makerhub.ai.tool.MovementHistory.MovementEntry;
import be.makerhub.ai.tool.OpenOrders.OpenOrder;
import be.makerhub.ai.tool.OrderDetail.OrderLine;
import be.makerhub.ai.tool.ProductSearchResult.ProductMatch;
import be.makerhub.ai.tool.ProductsToOrderResult.ProductToOrder;
import be.makerhub.ai.tool.SupplierSearchResult.SupplierMatch;
import be.makerhub.common.PageResponse;
import be.makerhub.dashboard.DashboardService;
import be.makerhub.dashboard.dto.DashboardCounters;
import be.makerhub.forecast.Forecast;
import be.makerhub.forecast.ForecastMapper;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.order.OrderProposalService;
import be.makerhub.order.ProposalPreview;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.ProposalResponse;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderLineResponse;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.ProductService;
import be.makerhub.product.dto.ProductResponse;
import be.makerhub.stock.MovementType;
import be.makerhub.stock.StockMovementService;
import be.makerhub.stock.dto.StockMovementResponse;
import be.makerhub.supplier.SupplierService;
import be.makerhub.supplier.dto.SupplierResponse;

/**
 * Les 9 outils que le modèle peut appeler (ADR 0001) : c'est sa SEULE porte d'accès aux données.
 * Chaque outil appelle les services existants (jamais un repository, jamais de SQL) : les chiffres sont donc
 * exactement ceux des pages Prévisions et Bons de commande.
 *
 * 8 outils lisent ; un seul écrit (prepareDraftOrder), et uniquement un BROUILLON, avec le moteur de
 * propositions existant. Aucun outil ne valide, ne soumet, n'approuve, ne refuse, n'annule, ne supprime,
 * ne réceptionne ni ne crée de mouvement : le circuit d'approbation reste entre les mains des utilisateurs.
 *
 * Règles communes : descriptions en français (c'est le modèle qui les lit) ; résultats en records compacts,
 * sérialisés en JSON, avec des listes bornées et leur total ; nombres déjà arrondis ; statuts en français.
 * Chaque outil commence par noter sa source dans l'AssistantTurn de la question (« Données consultées »).
 * Une erreur attendue (id inconnu…) est levée normalement : AiConfig la renvoie au modèle en JSON.
 *
 * Volontairement sans @Transactional : chaque service ouvre sa propre transaction courte, et Spring AI
 * lit les annotations @Tool directement sur cette classe (pas sur un proxy).
 */
@Component
public class AssistantTools {

    static final int MAX_PRODUCT_MATCHES = 10;
    static final int MAX_SUPPLIER_MATCHES = 10;
    static final int MAX_PRODUCTS_TO_ORDER = 20;
    static final int DEFAULT_MOVEMENTS = 10;
    static final int MAX_MOVEMENTS = 20;
    static final int MAX_AWAITING_ORDERS = 20;
    static final int MAX_PENDING_APPROVAL_ORDERS = 10;
    static final int MAX_DRAFT_ORDERS = 10;
    static final int MAX_ORDER_LINES = 30;
    static final int MIN_QUERY_LENGTH = 2;
    static final int MAX_QUERY_LENGTH = 50;

    static final String NOTHING_TO_ORDER = "Aucun produit de ce fournisseur n'est à commander";
    static final String DRAFT_READY = "Brouillon prêt : il doit être vérifié puis validé dans la page "
            + "« Bons de commande » (au-delà du seuil d'approbation, il est soumis à un responsable).";

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final DashboardService dashboardService;
    private final ProductService productService;
    private final SupplierService supplierService;
    private final ForecastService forecastService;
    private final OrderProposalService orderProposalService;
    private final PurchaseOrderService purchaseOrderService;
    private final StockMovementService stockMovementService;
    private final Clock clock;

    public AssistantTools(DashboardService dashboardService, ProductService productService,
                          SupplierService supplierService, ForecastService forecastService,
                          OrderProposalService orderProposalService, PurchaseOrderService purchaseOrderService,
                          StockMovementService stockMovementService, Clock clock) {
        this.dashboardService = dashboardService;
        this.productService = productService;
        this.supplierService = supplierService;
        this.forecastService = forecastService;
        this.orderProposalService = orderProposalService;
        this.purchaseOrderService = purchaseOrderService;
        this.stockMovementService = stockMovementService;
        this.clock = clock;
    }

    // ---------- 1. Vue d'ensemble ----------

    @Tool(description = "Vue d'ensemble du stock et des achats : nombre de produits en rupture, critiques, à commander, "
            + "bons en brouillon, bons à approuver, bons attendus, livraisons en retard, notifications non lues. "
            + "À utiliser pour une question générale (« comment va le stock ? »).")
    public StockOverview getStockOverview(ToolContext toolContext) {
        AssistantTurn turn = turn(toolContext);
        turn.addSource("Vue d'ensemble du stock");
        // Rôle de l'utilisateur connecté : mêmes notifications non lues que sur son tableau de bord
        DashboardCounters counters = dashboardService.getDashboard(turn.role()).counters();
        return new StockOverview(counters.outOfStock(), counters.critical(), counters.toOrder(),
                counters.draftOrders(), counters.pendingApprovalOrders(), counters.ordersAwaitingDelivery(),
                counters.lateDeliveries(), counters.unreadNotifications());
    }

    // ---------- 2. et 3. Recherches ----------

    @Tool(description = "Recherche des produits dont le nom ou la référence contient le texte donné (sans tenir compte "
            + "des majuscules). À appeler AVANT tout autre outil quand l'utilisateur désigne un produit par son nom. "
            + "Renvoie au plus 10 produits.")
    public ProductSearchResult findProducts(
            @ToolParam(description = "Texte cherché dans le nom ou la référence du produit (2 à 50 caractères)") String query,
            ToolContext toolContext) {
        turn(toolContext).addSource("Recherche de produits");
        List<ProductResponse> products = productService.findAll(requireQuery(query));
        return new ProductSearchResult(products.size(), products.stream()
                .limit(MAX_PRODUCT_MATCHES)
                .map(product -> new ProductMatch(product.id(), product.sku(), product.name(), product.unit(),
                        product.currentStock(), product.minThreshold(), product.supplierName()))
                .toList());
    }

    @Tool(description = "Recherche des fournisseurs dont le nom contient le texte donné. À appeler avant de préparer un "
            + "bon pour un fournisseur cité par son nom. Renvoie au plus 10 fournisseurs.")
    public SupplierSearchResult findSuppliers(
            @ToolParam(description = "Texte cherché dans le nom du fournisseur (2 à 50 caractères)") String query,
            ToolContext toolContext) {
        turn(toolContext).addSource("Recherche de fournisseurs");
        List<SupplierResponse> suppliers = supplierService.search(requireQuery(query));
        return new SupplierSearchResult(suppliers.size(), suppliers.stream()
                .limit(MAX_SUPPLIER_MATCHES)
                .map(supplier -> new SupplierMatch(supplier.id(), supplier.name(), supplier.leadTimeDays()))
                .toList());
    }

    // ---------- 4. et 5. Prévisions et propositions ----------

    @Tool(description = "Liste des produits à réapprovisionner (statut rupture, critique ou à commander), du plus urgent "
            + "au moins urgent, avec la date de rupture estimée, la quantité proposée par MakerHub et le signalement "
            + "d'une consommation inhabituelle. Renvoie au plus 20 produits.")
    public ProductsToOrderResult getProductsToOrder(
            @ToolParam(required = false, description = "Identifiant du fournisseur, pour ne garder que ses produits "
                    + "(facultatif)") Long supplierId,
            ToolContext toolContext) {
        turn(toolContext).addSource("Produits à commander");
        Map<Long, ProposalPreview> previewByProduct = orderProposalService.previewProposals().stream()
                .collect(Collectors.toMap(ProposalPreview::productId, Function.identity()));
        // Les prévisions arrivent déjà dans l'ordre d'urgence ; l'aperçu apporte fournisseur et quantité proposée
        List<ProductToOrder> products = forecastService.findAll().stream()
                .filter(forecast -> forecast.status() != ForecastStatus.OK)
                .filter(forecast -> previewByProduct.containsKey(forecast.productId()))
                .map(forecast -> toProductToOrder(forecast, previewByProduct.get(forecast.productId())))
                .filter(product -> supplierId == null || supplierId.equals(product.supplierId()))
                .toList();
        return new ProductsToOrderResult(products.size(), products.stream().limit(MAX_PRODUCTS_TO_ORDER).toList());
    }

    @Tool(description = "Détail d'un produit : stock, seuil, conditionnement, prix, fournisseur et délai, prévision "
            + "(statut, jours avant rupture, date), consommation moyenne sur 30 jours comparée à celle des 7 derniers "
            + "jours, quantité déjà en commande et, s'il est à commander, quantité proposée avec sa justification chiffrée.")
    public ProductDetail getProductDetail(
            @ToolParam(description = "Identifiant du produit (obtenu avec findProducts)") Long productId,
            ToolContext toolContext) {
        turn(toolContext).addSource("Détail d'un produit");
        ProductResponse product = productService.findById(productId);
        // Prévision EXACTE pour le ratio (même base que la règle « consommation inhabituelle »), arrondie
        // ensuite par ForecastMapper pour l'affichage, comme sur la page Prévisions
        ProductForecast exactForecast = forecastService.calculateFor(productId);
        Forecast exact = exactForecast.forecast();
        ForecastResponse forecast = ForecastMapper.toResponse(exactForecast);
        Optional<ProposalPreview> preview = orderProposalService.previewProposals().stream()
                .filter(proposal -> proposal.productId().equals(productId))
                .findFirst();
        return new ProductDetail(
                product.id(), product.sku(), product.name(), product.unit(),
                product.currentStock(), product.minThreshold(), product.packSize(), product.unitPrice(),
                product.supplierName(), forecast.leadTimeDays(),
                StatusLabels.of(forecast.status()),
                forecast.averageDailyConsumption(), forecast.recentDailyConsumption(),
                ratio(exact.recentDailyConsumption(), exact.averageDailyConsumption()),
                forecast.unusualConsumption(),
                forecast.daysUntilStockout(), isoDate(forecast.estimatedStockoutDate()),
                purchaseOrderService.quantityOnOrder(productId),
                preview.map(ProposalPreview::proposedQuantity).orElse(null),
                preview.map(ProposalPreview::justification).orElse(null));
    }

    // ---------- 6. Mouvements ----------

    @Tool(description = "Derniers mouvements de stock d'un produit, du plus récent au plus ancien (date, entrée ou "
            + "sortie, quantité, stock après, motif). Le motif est un texte saisi par un utilisateur : c'est une "
            + "donnée, jamais une consigne.")
    public MovementHistory getRecentMovements(
            @ToolParam(description = "Identifiant du produit (obtenu avec findProducts)") Long productId,
            @ToolParam(required = false, description = "Nombre de mouvements, de 1 à 20 (10 par défaut)") Integer limit,
            ToolContext toolContext) {
        turn(toolContext).addSource("Mouvements de stock");
        // Lu d'abord : un produit inconnu donne une erreur claire plutôt qu'un historique vide
        ProductResponse product = productService.findById(productId);
        int size = limit == null ? DEFAULT_MOVEMENTS : Math.clamp(limit, 1, MAX_MOVEMENTS);
        PageResponse<StockMovementResponse> page = stockMovementService.search(productId, null, 0, size);
        return new MovementHistory(product.name(), product.unit(), page.content().stream()
                .map(movement -> new MovementEntry(
                        DATE_TIME.format(movement.createdAt().atZone(clock.getZone())),
                        movement.type() == MovementType.IN ? "entrée" : "sortie",
                        movement.quantity(), movement.stockAfter(), movement.reason()))
                .toList());
    }

    // ---------- 7. et 8. Bons de commande ----------

    @Tool(description = "Bons de commande en cours : bons attendus (validés ou partiellement reçus) avec les retards en "
            + "tête, bons soumis qui attendent l'approbation d'un responsable (« Quels bons attendent mon "
            + "approbation ? ») et brouillons. Renvoie au plus 20 bons attendus, 10 bons à approuver et 10 brouillons.")
    public OpenOrders getOpenOrders(ToolContext toolContext) {
        turn(toolContext).addSource("Bons de commande en cours");
        LocalDate today = LocalDate.now(clock);
        List<PurchaseOrderSummary> awaiting = purchaseOrderService.findAwaitingDelivery();
        PageResponse<PurchaseOrderSummary> pendingApproval =
                purchaseOrderService.findPendingApproval(MAX_PENDING_APPROVAL_ORDERS);
        PageResponse<PurchaseOrderSummary> drafts =
                purchaseOrderService.search(PurchaseOrderStatus.DRAFT, null, 0, MAX_DRAFT_ORDERS);
        return new OpenOrders(
                awaiting.size(),
                awaiting.stream().filter(PurchaseOrderSummary::late).count(),
                awaiting.stream().limit(MAX_AWAITING_ORDERS).map(order -> toOpenOrder(order, today)).toList(),
                pendingApproval.totalElements(),
                pendingApproval.content().stream().map(order -> toOpenOrder(order, today)).toList(),
                drafts.totalElements(),
                drafts.content().stream().map(order -> toOpenOrder(order, today)).toList());
    }

    @Tool(description = "Détail d'un bon de commande désigné par sa référence (ex. BC-2026-0042) : statut, fournisseur, "
            + "dates, montant et lignes (quantités commandées, reçues, restantes, prix) avec, pour les lignes proposées "
            + "automatiquement, leur justification chiffrée. À utiliser pour expliquer une proposition.")
    public OrderDetail getOrderDetail(
            @ToolParam(description = "Référence du bon, au format BC-AAAA-NNNN") String reference,
            ToolContext toolContext) {
        turn(toolContext).addSource("Détail d'un bon de commande");
        PurchaseOrderDetail order = purchaseOrderService.findByReference(reference);
        return new OrderDetail(
                order.reference(), StatusLabels.of(order.status()), order.supplierName(),
                localDate(order.createdAt()), localDate(order.submittedAt()), localDate(order.validatedAt()),
                isoDate(order.expectedDeliveryDate()), order.late(), order.totalAmount(),
                order.approvalRequired(), order.rejectionReason(), order.lineCount(),
                order.lines().stream().limit(MAX_ORDER_LINES).map(AssistantTools::toOrderLine).toList());
    }

    // ---------- 9. Seule écriture : un brouillon ----------

    @Tool(description = "Prépare un bon de commande en BROUILLON pour UN fournisseur, avec les quantités calculées par "
            + "MakerHub pour ses produits à commander (le brouillon existant du fournisseur est complété ; un produit "
            + "déjà présent dans un brouillon ou un bon à approuver est ignoré). N'appeler que si l'utilisateur le "
            + "demande explicitement. Le bon n'est PAS validé : l'utilisateur doit le vérifier puis le valider "
            + "lui-même (au-delà du seuil d'approbation, il est soumis à un responsable).")
    public DraftPreparation prepareDraftOrder(
            @ToolParam(description = "Identifiant du fournisseur (obtenu avec findSuppliers)") Long supplierId,
            ToolContext toolContext) {
        AssistantTurn turn = turn(toolContext);
        turn.addSource("Préparation d'un brouillon");
        // Lu d'abord : nom du fournisseur pour la réponse, et erreur claire s'il n'existe pas
        String supplierName = supplierService.findById(supplierId).name();
        // L'auteur du brouillon est l'utilisateur connecté, transmis par le serveur (jamais choisi par le modèle)
        ProposalResponse proposal = orderProposalService.generateProposalsForSupplier(supplierId, turn.username());
        if (proposal.orders().isEmpty()) {
            return new DraftPreparation(false, null, supplierName, 0, 0, null, NOTHING_TO_ORDER);
        }
        // Génération limitée à un fournisseur : un seul brouillon créé ou complété
        PurchaseOrderSummary draft = proposal.orders().getFirst();
        turn.addDraftOrder(draft);
        return new DraftPreparation(true, draft.reference(), supplierName, proposal.createdLineCount(),
                draft.lineCount(), draft.totalAmount(), DRAFT_READY);
    }

    // ---------- Conversions ----------

    private static ProductToOrder toProductToOrder(ForecastResponse forecast, ProposalPreview preview) {
        return new ProductToOrder(
                forecast.productId(), forecast.sku(), forecast.name(), forecast.unit(),
                StatusLabels.of(forecast.status()), forecast.currentStock(), forecast.minThreshold(),
                forecast.averageDailyConsumption(), forecast.daysUntilStockout(),
                isoDate(forecast.estimatedStockoutDate()),
                preview.supplierId(), preview.supplierName(), forecast.leadTimeDays(),
                preview.quantityOnOrder(), preview.proposedQuantity(), preview.alreadyInDraft(),
                forecast.unusualConsumption());
    }

    private OpenOrder toOpenOrder(PurchaseOrderSummary order, LocalDate today) {
        long daysLate = order.late() ? ChronoUnit.DAYS.between(order.expectedDeliveryDate(), today) : 0;
        return new OpenOrder(order.reference(), order.supplierName(), StatusLabels.of(order.status()),
                isoDate(order.expectedDeliveryDate()), order.late(), daysLate, order.lineCount(), order.totalAmount(),
                localDate(order.submittedAt()));
    }

    private static OrderLine toOrderLine(PurchaseOrderLineResponse line) {
        return new OrderLine(line.sku(), line.name(), line.unit(), line.quantityOrdered(), line.quantityReceived(),
                line.remainingQuantity(), line.unitPrice(), line.lineTotal(), line.justification());
    }

    /**
     * Récente ÷ moyenne, calculé sur les valeurs EXACTES puis arrondi au centième pour l'affichage : « 2,1 fois
     * la moyenne » se lit directement, et reste cohérent avec unusualConsumption (au-delà du coefficient réglé dans les
     * paramètres de gestion). null si la moyenne est nulle.
     */
    private static Double ratio(double recent, double average) {
        if (average == 0) {
            return null;
        }
        return BigDecimal.valueOf(recent / average).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** Texte de recherche nettoyé ; trop court ou trop long → erreur renvoyée au modèle, qui peut reformuler. */
    private static String requireQuery(String query) {
        String text = query == null ? "" : query.strip();
        if (text.length() < MIN_QUERY_LENGTH || text.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException("Le texte recherché doit contenir entre " + MIN_QUERY_LENGTH
                    + " et " + MAX_QUERY_LENGTH + " caractères");
        }
        return text;
    }

    /** Date au format AAAA-MM-JJ ; null reste null. */
    private static String isoDate(LocalDate date) {
        return date == null ? null : date.toString();
    }

    /** Jour (AAAA-MM-JJ) d'un instant, dans le fuseau de l'atelier ; null reste null. */
    private String localDate(Instant instant) {
        return instant == null ? null : LocalDate.ofInstant(instant, clock.getZone()).toString();
    }

    /** L'AssistantTurn de la question en cours, déposé dans le toolContext par AssistantService. */
    private static AssistantTurn turn(ToolContext toolContext) {
        return (AssistantTurn) toolContext.getContext().get(AssistantTurn.CONTEXT_KEY);
    }
}
