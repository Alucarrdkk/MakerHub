package be.makerhub.forecast;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.product.Product;
import be.makerhub.product.ProductRepository;
import be.makerhub.product.ProductService;
import be.makerhub.settings.AppSettingsService;
import be.makerhub.settings.ManagementSettings;
import be.makerhub.stock.ProductOutflow;
import be.makerhub.stock.StockMovementRepository;

/**
 * Prévision des ruptures, CALCULÉE à la demande (rien n'est enregistré) : elle reflète donc toujours
 * le stock et l'historique du moment.
 *
 * Ce service ne fait qu'assembler les données (produits + totaux de sorties) ; les formules sont dans
 * ForecastCalculator. Il est prévu pour être réutilisé par les étapes suivantes (propositions de commande,
 * tableau de bord, assistant IA).
 */
@Service
@Transactional(readOnly = true)
public class ForecastService {

    /**
     * Ordre d'urgence : statut du plus grave au moins grave (ordre de l'enum), puis rupture la plus proche
     * (un produit sans rupture prévisible passe en dernier), puis nom pour un ordre stable.
     * Le tri porte sur les jours affichés (tronqués au dixième) : deux produits affichant
     * le même nombre de jours sont donc rangés par nom, ce qui reste cohérent à l'écran.
     */
    private static final Comparator<ForecastResponse> BY_URGENCY = Comparator
            .comparing(ForecastResponse::status)
            .thenComparing(ForecastResponse::daysUntilStockout, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(ForecastResponse::name);

    private final ProductRepository productRepository;
    private final ProductService productService;
    private final StockMovementRepository stockMovementRepository;
    // Marge de commande et coefficient de consommation inhabituelle, réglables par le responsable
    private final AppSettingsService appSettingsService;
    private final Clock clock;

    public ForecastService(ProductRepository productRepository, ProductService productService,
                           StockMovementRepository stockMovementRepository, AppSettingsService appSettingsService,
                           Clock clock) {
        this.productRepository = productRepository;
        this.productService = productService;
        this.stockMovementRepository = stockMovementRepository;
        this.appSettingsService = appSettingsService;
        this.clock = clock;
    }

    /** Prévisions de tous les produits pour l'API (valeurs arrondies), les plus urgentes en premier. */
    public List<ForecastResponse> findAll() {
        return calculateAll().stream()
                .map(ForecastMapper::toResponse)
                .sorted(BY_URGENCY)
                .toList();
    }

    /** Prévision d'un seul produit pour l'API (valeurs arrondies) ; 404 s'il n'existe pas. */
    public ForecastResponse findByProductId(Long productId) {
        return ForecastMapper.toResponse(calculateFor(productId));
    }

    /**
     * Prévisions BRUTES (valeurs exactes) de tous les produits, dans l'ordre des noms.
     * À utiliser pour les calculs des autres fonctionnalités (ex. quantité proposée d'un bon de commande).
     * Les paramètres de gestion sont lus UNE fois : tous les produits sont évalués avec les mêmes règles.
     */
    public List<ProductForecast> calculateAll() {
        // null = tous les produits : deux requêtes agrégées au total, quel que soit le nombre de produits
        Map<Long, Long> outLast30Days = outflowsSince(ForecastCalculator.CONSUMPTION_WINDOW_DAYS, null);
        Map<Long, Long> outLast7Days = outflowsSince(ForecastCalculator.RECENT_WINDOW_DAYS, null);
        LocalDate today = LocalDate.now(clock);
        ForecastRules rules = currentRules();

        return productRepository.findAllByOrderByNameAsc().stream()
                .map(product -> calculate(product, outLast30Days, outLast7Days, today, rules))
                .toList();
    }

    /** Prévision BRUTE (valeurs exactes) d'un produit ; ResourceNotFoundException (404) s'il n'existe pas. */
    public ProductForecast calculateFor(Long productId) {
        Product product = productService.getProduct(productId);
        return calculate(product,
                outflowsSince(ForecastCalculator.CONSUMPTION_WINDOW_DAYS, productId),
                outflowsSince(ForecastCalculator.RECENT_WINDOW_DAYS, productId),
                LocalDate.now(clock),
                currentRules());
    }

    /** Règles réglables en vigueur (paramètres de gestion), relues à chaque calcul : jamais de valeur périmée. */
    private ForecastRules currentRules() {
        ManagementSettings settings = appSettingsService.current();
        return new ForecastRules(settings.orderMarginDays(), settings.unusualConsumptionRatio().doubleValue());
    }

    private static ProductForecast calculate(Product product, Map<Long, Long> outLast30Days,
                                             Map<Long, Long> outLast7Days, LocalDate today, ForecastRules rules) {
        // Un produit absent des totaux n'a eu aucune sortie sur la période
        Forecast forecast = ForecastCalculator.calculate(
                product.getCurrentStock(),
                product.getMinThreshold(),
                product.getSupplier().getLeadTimeDays(),
                outLast30Days.getOrDefault(product.getId(), 0L),
                outLast7Days.getOrDefault(product.getId(), 0L),
                today,
                rules);
        return new ProductForecast(product, forecast);
    }

    /**
     * Totaux des sorties par produit sur les N derniers jours, comptés à partir de l'instant présent
     * (maintenant − N jours) : une fenêtre glissante, indépendante de l'heure de la journée.
     */
    private Map<Long, Long> outflowsSince(int days, Long productId) {
        Instant since = clock.instant().minus(days, ChronoUnit.DAYS);
        return stockMovementRepository.sumOutflowsByProductSince(productId, since).stream()
                .collect(Collectors.toMap(ProductOutflow::productId, ProductOutflow::totalQuantity));
    }
}
