package be.makerhub.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.product.Product;
import be.makerhub.product.ProductRepository;
import be.makerhub.product.ProductService;
import be.makerhub.product.VatRate;
import be.makerhub.settings.AppSettingsService;
import be.makerhub.settings.SettingsTestData;
import be.makerhub.stock.ProductOutflow;
import be.makerhub.stock.StockMovementRepository;
import be.makerhub.supplier.Supplier;

/**
 * Tests unitaires de ForecastService : assemblage des produits et des totaux de sorties, fenêtres
 * de temps, arrondis et tri. Les repositories sont simulés et l'horloge est FIXE (10/11/2026 à 10 h UTC),
 * ce qui rend les dates de rupture prévisibles. Les formules elles-mêmes sont testées dans ForecastCalculatorTest.
 */
@ExtendWith(MockitoExtension.class)
class ForecastServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-10T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    private static final Instant SINCE_30_DAYS = NOW.minus(30, ChronoUnit.DAYS);
    private static final Instant SINCE_7_DAYS = NOW.minus(7, ChronoUnit.DAYS);

    // Délai de livraison de 4 jours
    private static final Supplier SUPPLIER = new Supplier("Filaments Benelux", null, null, 4);

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ProductService productService;

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private AppSettingsService appSettingsService;

    private ForecastService forecastService;

    @BeforeEach
    void setUp() {
        // L'horloge n'est pas un mock : une vraie horloge arrêtée sur NOW suffit
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        forecastService = new ForecastService(productRepository, productService, stockMovementRepository,
                appSettingsService, fixedClock);
        // lenient : un produit introuvable arrête le calcul avant la lecture des paramètres
        lenient().when(appSettingsService.current()).thenReturn(SettingsTestData.DEFAULT_SETTINGS);
    }

    @Test
    void findByProductId_combinesProductAndOutflowsOfBothWindows() {
        when(productService.getProduct(1L)).thenReturn(product(1L, "PLA blanc", 3, 5));
        // Fenêtres comptées depuis l'instant présent : maintenant − 30 jours et maintenant − 7 jours
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_30_DAYS))
                .thenReturn(List.of(new ProductOutflow(1L, 14)));
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_7_DAYS))
                .thenReturn(List.of(new ProductOutflow(1L, 4)));

        ForecastResponse response = forecastService.findByProductId(1L);

        assertThat(response.productId()).isEqualTo(1L);
        assertThat(response.sku()).isEqualTo("SKU-1");
        assertThat(response.name()).isEqualTo("PLA blanc");
        assertThat(response.unit()).isEqualTo("bobine");
        assertThat(response.currentStock()).isEqualTo(3);
        assertThat(response.minThreshold()).isEqualTo(5);
        assertThat(response.supplierName()).isEqualTo("Filaments Benelux");
        assertThat(response.leadTimeDays()).isEqualTo(4);
        // 14 ÷ 30 = 0,4666... affiché 0,47 ; 4 ÷ 7 = 0,5714... affiché 0,57
        assertThat(response.averageDailyConsumption()).isEqualTo(0.47);
        assertThat(response.recentDailyConsumption()).isEqualTo(0.57);
        // 3 ÷ 0,4666... = 6,428... affiché 6,4 ; rupture dans 6 jours entiers
        assertThat(response.daysUntilStockout()).isEqualTo(6.4);
        assertThat(response.estimatedStockoutDate()).isEqualTo(TODAY.plusDays(6));
        // Stock (3) sous le seuil (5), rupture après le délai (4 j) : à commander
        assertThat(response.status()).isEqualTo(ForecastStatus.TO_ORDER);
        assertThat(response.unusualConsumption()).isFalse();
    }

    /**
     * Même produit que ci-dessus (rupture dans 6,43 jours), mais avec son propre délai de 7 jours alors que le
     * délai habituel du fournisseur est de 4 jours : c'est le délai du produit qui décide du statut.
     * Avec celui du fournisseur, le produit serait seulement « à commander ».
     */
    @Test
    void findByProductId_usesTheProductLeadTimeRatherThanTheSupplierOne() {
        Product product = product(1L, "PLA blanc", 3, 5);
        product.setLeadTimeDays(7);
        when(productService.getProduct(1L)).thenReturn(product);
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_30_DAYS))
                .thenReturn(List.of(new ProductOutflow(1L, 14)));
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_7_DAYS)).thenReturn(List.of());

        ForecastResponse response = forecastService.findByProductId(1L);

        assertThat(response.leadTimeDays()).isEqualTo(7);
        // 6,43 jours avant rupture < 7 jours de délai : la commande arriverait trop tard
        assertThat(response.status()).isEqualTo(ForecastStatus.CRITICAL);
    }

    @Test
    void findByProductId_roundsDaysDownSoThatDisplayedDaysMatchTheDate() {
        // 750 ÷ 30 = 25 par jour ; 124 ÷ 25 = 4,96 jours exacts
        when(productService.getProduct(1L)).thenReturn(product(1L, "Vis", 124, 5));
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_30_DAYS))
                .thenReturn(List.of(new ProductOutflow(1L, 750)));
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_7_DAYS)).thenReturn(List.of());

        ForecastResponse response = forecastService.findByProductId(1L);

        // Un arrondi au plus proche afficherait 5,0 jours avec une date à + 4 : contradictoire
        assertThat(response.daysUntilStockout()).isEqualTo(4.9);
        assertThat(response.estimatedStockoutDate()).isEqualTo(TODAY.plusDays(4));
    }

    @Test
    void calculateFor_returnsProductWithExactUnroundedValues() {
        Product product = product(1L, "PLA blanc", 3, 5);
        when(productService.getProduct(1L)).thenReturn(product);
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_30_DAYS))
                .thenReturn(List.of(new ProductOutflow(1L, 14)));
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_7_DAYS))
                .thenReturn(List.of(new ProductOutflow(1L, 4)));

        ProductForecast result = forecastService.calculateFor(1L);

        assertThat(result.product()).isSameAs(product);
        // Valeurs exactes, sans l'arrondi de l'affichage (0,47 / 0,57 / 6,4 dans l'API)
        assertThat(result.forecast().averageDailyConsumption()).isEqualTo(14.0 / 30);
        assertThat(result.forecast().recentDailyConsumption()).isEqualTo(4.0 / 7);
        assertThat(result.forecast().daysUntilStockout()).isEqualTo(3 / (14.0 / 30));
        assertThat(result.forecast().status()).isEqualTo(ForecastStatus.TO_ORDER);
    }

    @Test
    void calculateAll_returnsExactValuesInNameOrderWithoutSorting() {
        when(productRepository.findAllByOrderByNameAsc()).thenReturn(List.of(
                product(1L, "A - sans consommation", 50, 5),
                product(2L, "B - en rupture", 0, 5)));
        when(stockMovementRepository.sumOutflowsByProductSince(null, SINCE_30_DAYS))
                .thenReturn(List.of(new ProductOutflow(2L, 14)));
        when(stockMovementRepository.sumOutflowsByProductSince(null, SINCE_7_DAYS)).thenReturn(List.of());

        List<ProductForecast> results = forecastService.calculateAll();

        // Ordre des noms conservé : le tri par urgence est réservé à l'API (findAll)
        assertThat(results).extracting(result -> result.product().getId()).containsExactly(1L, 2L);
        assertThat(results.get(0).forecast().averageDailyConsumption()).isZero();
        assertThat(results.get(1).forecast().averageDailyConsumption()).isEqualTo(14.0 / 30);
        assertThat(results.get(1).forecast().status()).isEqualTo(ForecastStatus.OUT_OF_STOCK);
    }

    @Test
    void findByProductId_withoutOutflows_hasZeroConsumptionAndNoStockoutDate() {
        when(productService.getProduct(1L)).thenReturn(product(1L, "PLA noir", 12, 5));
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_30_DAYS)).thenReturn(List.of());
        when(stockMovementRepository.sumOutflowsByProductSince(1L, SINCE_7_DAYS)).thenReturn(List.of());

        ForecastResponse response = forecastService.findByProductId(1L);

        assertThat(response.averageDailyConsumption()).isZero();
        assertThat(response.recentDailyConsumption()).isZero();
        assertThat(response.daysUntilStockout()).isNull();
        assertThat(response.estimatedStockoutDate()).isNull();
        assertThat(response.status()).isEqualTo(ForecastStatus.OK);
    }

    @Test
    void findByProductId_withUnknownProduct_throwsResourceNotFoundException() {
        when(productService.getProduct(99L)).thenThrow(new ResourceNotFoundException("Produit introuvable (id 99)"));

        assertThatThrownBy(() -> forecastService.findByProductId(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void findAll_queriesAllProductsOncePerWindowAndSortsByUrgency() {
        // Liste renvoyée par la base triée par nom, volontairement dans un autre ordre que l'urgence
        when(productRepository.findAllByOrderByNameAsc()).thenReturn(List.of(
                product(1L, "A - sans consommation", 50, 5),   // OK, aucune rupture prévisible
                product(2L, "B - rupture lointaine", 100, 5),  // OK, 100 jours
                product(3L, "C - à commander tard", 10, 5),    // TO_ORDER, 10 jours
                product(4L, "D - critique", 3, 5),             // CRITICAL, 3 jours
                product(5L, "E - à commander tôt", 6, 5),      // TO_ORDER, 6 jours
                product(6L, "F - en rupture", 0, 5),           // OUT_OF_STOCK
                product(7L, "G - aussi à commander tard", 10, 5))); // TO_ORDER, 10 jours (départagé par le nom)
        // null = tous les produits : une requête par fenêtre ; chaque produit consomme 1 par jour (30 sur 30 jours)
        when(stockMovementRepository.sumOutflowsByProductSince(null, SINCE_30_DAYS)).thenReturn(List.of(
                new ProductOutflow(2L, 30), new ProductOutflow(3L, 30), new ProductOutflow(4L, 30),
                new ProductOutflow(5L, 30), new ProductOutflow(6L, 30), new ProductOutflow(7L, 30)));
        when(stockMovementRepository.sumOutflowsByProductSince(null, SINCE_7_DAYS)).thenReturn(List.of());

        List<ForecastResponse> forecasts = forecastService.findAll();

        assertThat(forecasts).extracting(ForecastResponse::productId)
                .containsExactly(6L, 4L, 5L, 3L, 7L, 2L, 1L);
        assertThat(forecasts).extracting(ForecastResponse::status).containsExactly(
                ForecastStatus.OUT_OF_STOCK, ForecastStatus.CRITICAL,
                ForecastStatus.TO_ORDER, ForecastStatus.TO_ORDER, ForecastStatus.TO_ORDER,
                ForecastStatus.OK, ForecastStatus.OK);
    }

    @Test
    void findAll_detectsUnusualConsumption() {
        when(productRepository.findAllByOrderByNameAsc()).thenReturn(List.of(product(1L, "Vis M4", 150, 20)));
        // Moyenne 30 ÷ 30 = 1 par jour, récente 14 ÷ 7 = 2 par jour > 1,5
        when(stockMovementRepository.sumOutflowsByProductSince(null, SINCE_30_DAYS))
                .thenReturn(List.of(new ProductOutflow(1L, 30)));
        when(stockMovementRepository.sumOutflowsByProductSince(null, SINCE_7_DAYS))
                .thenReturn(List.of(new ProductOutflow(1L, 14)));

        ForecastResponse response = forecastService.findAll().getFirst();

        assertThat(response.averageDailyConsumption()).isEqualTo(1.0);
        assertThat(response.recentDailyConsumption()).isEqualTo(2.0);
        assertThat(response.unusualConsumption()).isTrue();
    }

    /**
     * Product n'a pas de setter pour l'id (généré par la base) ni pour le stock (modifié uniquement par
     * un mouvement) : le test écrit directement ces champs pour simuler un produit relu en base.
     */
    private static Product product(Long id, String name, int stock, int minThreshold) {
        Product product = new Product("SKU-" + id, name, "bobine", minThreshold, 1, BigDecimal.ONE, VatRate.STANDARD, SUPPLIER.getLeadTimeDays(), SUPPLIER);
        ReflectionTestUtils.setField(product, "id", id);
        ReflectionTestUtils.setField(product, "currentStock", stock);
        return product;
    }
}
