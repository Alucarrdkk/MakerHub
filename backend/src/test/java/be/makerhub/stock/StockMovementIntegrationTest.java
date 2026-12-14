package be.makerhub.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.IntegrationTest;
import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.Pagination;
import be.makerhub.product.Product;
import be.makerhub.product.ProductRepository;
import be.makerhub.stock.dto.StockMovementRequest;
import be.makerhub.stock.dto.StockMovementResponse;
import be.makerhub.supplier.Supplier;
import be.makerhub.supplier.SupplierRepository;

/**
 * Mouvements de stock : mise à jour du stock, refus d'un stock négatif, validation, filtres,
 * pagination, auteur, suppression d'un produit avec historique et sorties simultanées.
 *
 * La plupart des tests créent leur propre produit (stock initial 0) et filtrent sur lui : leurs résultats
 * ne dépendent pas de l'historique de démonstration. Exceptions : les comptes du seed (connexion, nom de
 * l'auteur), le fournisseur « Visserie Express », et les listes sans filtre produit (filtre par type seul,
 * taille de page maximale, lecture hors transaction), qui contiennent aussi les mouvements du seed.
 */
class StockMovementIntegrationTest extends IntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StockMovementService stockMovementService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private SupplierRepository supplierRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void findAllAndCreate_withoutToken_return401() throws Exception {
        mockMvc.perform(get("/api/stock-movements"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/stock-movements")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(movementJson(1, "IN", 5)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void entryThenExit_updateProductStockAndRecordStockAfter() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-MVT-01");

        createMovement(bearer, movementJson(productId, "IN", 10))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.productId").value(productId))
                .andExpect(jsonPath("$.productSku").value("TST-MVT-01"))
                .andExpect(jsonPath("$.productName").value("Produit de test"))
                .andExpect(jsonPath("$.unit").value("pièce"))
                .andExpect(jsonPath("$.type").value("IN"))
                .andExpect(jsonPath("$.quantity").value(10))
                .andExpect(jsonPath("$.stockAfter").value(10))
                .andExpect(jsonPath("$.reason").value("Réception"))
                .andExpect(jsonPath("$.createdByName").value("Marc Magasinier"))
                // Instant ISO-8601 en UTC, ex. 2026-11-10T08:15:00.123456Z
                .andExpect(jsonPath("$.createdAt", matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}.*Z")));
        assertProductStock(bearer, productId, 10);

        createMovement(bearer, movementJson(productId, "OUT", 4))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("OUT"))
                .andExpect(jsonPath("$.stockAfter").value(6));
        assertProductStock(bearer, productId, 6);
    }

    @Test
    void exitAboveStock_returns409AndChangesNothing() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-MVT-02");
        createMovement(bearer, movementJson(productId, "IN", 10)).andExpect(status().isCreated());

        createMovement(bearer, movementJson(productId, "OUT", 11))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Stock insuffisant : 10 disponible(s)"));

        assertProductStock(bearer, productId, 10);
        // Seule l'entrée initiale existe : la sortie refusée n'a laissé aucune trace
        mockMvc.perform(get("/api/stock-movements").param("productId", String.valueOf(productId))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].type").value("IN"));
    }

    @Test
    void exitOfWholeStock_isAllowedAndLeavesZero() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-MVT-03");
        createMovement(bearer, movementJson(productId, "IN", 7)).andExpect(status().isCreated());

        createMovement(bearer, movementJson(productId, "OUT", 7))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockAfter").value(0));
        assertProductStock(bearer, productId, 0);
    }

    @Test
    void create_withInvalidData_returns400WithFieldErrors() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        createMovement(bearer, """
                {"productId": null, "type": null, "quantity": 0, "reason": "%s"}
                """.formatted("x".repeat(201)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.productId").exists())
                .andExpect(jsonPath("$.fieldErrors.type").exists())
                .andExpect(jsonPath("$.fieldErrors.quantity").exists())
                .andExpect(jsonPath("$.fieldErrors.reason").exists());

        // Quantité absente : refusée elle aussi (pas de valeur 0 par défaut)
        createMovement(bearer, """
                {"productId": 1, "type": "IN"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.quantity").exists());
    }

    @Test
    void create_withQuantityAboveMaximum_returns400() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        createMovement(bearer, movementJson(1, "IN", 1_000_001))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.quantity").value("La quantité ne peut pas dépasser 1 000 000"));
    }

    @Test
    void create_withUnknownType_returns400() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        createMovement(bearer, movementJson(1, "SIDEWAYS", 5))
                .andExpect(status().isBadRequest());
    }

    @Test
    void create_withUnknownProduct_returns404() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        createMovement(bearer, movementJson(999999, "IN", 5))
                .andExpect(status().isNotFound());
    }

    @Test
    void create_withBlankReason_storesNullAndRecordsConnectedUserAsAuthor() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long productId = createProduct(bearer, "TST-MVT-04");

        createMovement(bearer, """
                {"productId": %d, "type": "IN", "quantity": 3, "reason": "   "}
                """.formatted(productId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reason").isEmpty())
                .andExpect(jsonPath("$.createdByName").value("Rita Responsable"));
    }

    @Test
    void findAll_newestFirst_withProductAndTypeFilters() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-MVT-05");
        createMovement(bearer, movementJson(productId, "IN", 10)).andExpect(status().isCreated());
        createMovement(bearer, movementJson(productId, "OUT", 3)).andExpect(status().isCreated());
        createMovement(bearer, movementJson(productId, "IN", 2)).andExpect(status().isCreated());

        // Du plus récent au plus ancien
        mockMvc.perform(get("/api/stock-movements").param("productId", String.valueOf(productId))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].quantity").value(contains(2, 3, 10)))
                .andExpect(jsonPath("$.content[*].stockAfter").value(contains(9, 7, 10)));

        // Filtres combinés : produit ET type
        mockMvc.perform(get("/api/stock-movements").param("productId", String.valueOf(productId)).param("type", "IN")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].quantity").value(contains(2, 10)));

        mockMvc.perform(get("/api/stock-movements").param("productId", String.valueOf(productId)).param("type", "OUT")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].quantity").value(contains(3)));

        // Filtre sur le type seul : tous les produits, uniquement des sorties.
        // La liste ne doit pas être vide (au moins la sortie créée ci-dessus), sinon everyItem passerait à tort
        mockMvc.perform(get("/api/stock-movements").param("type", "OUT").param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", not(empty())))
                .andExpect(jsonPath("$.content[*].type").value(everyItem(is("OUT"))));
    }

    /**
     * create() rejoint la transaction de l'appelant (cas de la future réception des commandes) :
     * les entités chargées et modifiées avant l'appel doivent rester gérées par Hibernate, et leurs
     * modifications être enregistrées. Le produit, déjà en mémoire avec l'ancien stock, doit quand même
     * donner le stock réel (stockAfter et API produits).
     */
    @Test
    void create_insideExistingTransaction_keepsLoadedEntitiesManagedAndReturnsRealStock() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-MVT-08");
        long supplierId = supplierIdByName(bearer, "Visserie Express");

        // Entités chargées et modifiées AVANT le mouvement, dans la transaction du test
        Supplier supplier = supplierRepository.findById(supplierId).orElseThrow();
        supplier.setPhone("0499 11 22 33");
        Product product = productRepository.findById(productId).orElseThrow();
        product.setName("Nom modifié avant le mouvement");

        StockMovementResponse entry = stockMovementService.create(
                new StockMovementRequest(productId, MovementType.IN, 8, null), MAGASINIER);
        StockMovementResponse exit = stockMovementService.create(
                new StockMovementRequest(productId, MovementType.OUT, 3, null), MAGASINIER);

        // Toujours gérées : une modification faite APRÈS les mouvements est encore suivie
        assertThat(entityManager.contains(supplier)).isTrue();
        assertThat(entityManager.contains(product)).isTrue();
        supplier.setEmail("contact@visserie.be");

        assertThat(entry.stockAfter()).isEqualTo(8);
        assertThat(exit.stockAfter()).isEqualTo(5);
        assertThat(product.getCurrentStock()).isEqualTo(5);
        assertProductStock(bearer, productId, 5);

        // La transaction de test n'est jamais validée : on force l'envoi des modifications avant de relire en SQL
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("SELECT phone FROM suppliers WHERE id = ?", String.class, supplierId))
                .isEqualTo("0499 11 22 33");
        assertThat(jdbcTemplate.queryForObject("SELECT email FROM suppliers WHERE id = ?", String.class, supplierId))
                .isEqualTo("contact@visserie.be");
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM products WHERE id = ?", String.class, productId))
                .isEqualTo("Nom modifié avant le mouvement");
        assertThat(jdbcTemplate.queryForObject("SELECT current_stock FROM products WHERE id = ?", Integer.class, productId))
                .isEqualTo(5);
    }

    @Test
    void findAll_paginatesAndCapsPageSize() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-MVT-06");
        createMovement(bearer, movementJson(productId, "IN", 1)).andExpect(status().isCreated());
        createMovement(bearer, movementJson(productId, "IN", 2)).andExpect(status().isCreated());
        createMovement(bearer, movementJson(productId, "IN", 3)).andExpect(status().isCreated());

        mockMvc.perform(get("/api/stock-movements").param("productId", String.valueOf(productId))
                        .param("page", "0").param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].quantity").value(contains(3, 2)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get("/api/stock-movements").param("productId", String.valueOf(productId))
                        .param("page", "1").param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].quantity").value(contains(1)))
                .andExpect(jsonPath("$.page").value(1));

        // Taille demandée trop grande : ramenée au maximum autorisé
        mockMvc.perform(get("/api/stock-movements").param("size", "5000")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(Pagination.MAX_PAGE_SIZE));
    }

    @Test
    void deleteProduct_withMovements_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-MVT-07");
        createMovement(bearer, movementJson(productId, "IN", 1)).andExpect(status().isCreated());

        mockMvc.perform(delete("/api/products/" + productId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Ce produit a des mouvements de stock : il ne peut pas être supprimé"));
    }

    /**
     * Exécuté HORS de la transaction de test : sans elle, la session Hibernate se ferme à la fin du service,
     * et une LazyInitializationException apparaîtrait si le produit ou l'auteur n'était pas chargé avec la page.
     * Ce test ne fait que lire l'historique du seed : il ne laisse aucune donnée en base.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void findAll_outsideTestTransaction_loadsProductAndAuthorWithoutLazyError() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/stock-movements").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(20)))
                .andExpect(jsonPath("$.content[0].productSku").isNotEmpty())
                .andExpect(jsonPath("$.content[?(@.createdByName)]").isNotEmpty());
    }

    /**
     * Sorties simultanées dont la somme dépasse le stock. À chaque tour, le stock est remis à 10 puis
     * 6 threads demandent chacun une sortie de 3 au même instant (18 demandés pour 10 disponibles).
     * Le service est appelé directement, chaque thread ayant sa propre transaction.
     *
     * Ce que le test prouve : quel que soit l'ordre d'exécution, exactement 3 sorties passent, les 3 autres
     * sont refusées (409), le stock final vaut 1 (jamais négatif, aucune mise à jour perdue) et seules les
     * sorties acceptées laissent un mouvement. Le loquet libère les 6 threads ensemble pour que leurs
     * transactions se chevauchent, et répéter 5 tours multiplie les entrelacements essayés. Ce qu'il ne prouve pas :
     * un ordre précis d'exécution, que l'on ne peut pas forcer ; le résultat attendu, lui, ne dépend
     * d'aucun ordre, d'où un test stable.
     *
     * HORS transaction de test (NOT_SUPPORTED), sinon tous les appels partageraient la même transaction.
     * Les données sont donc réellement enregistrées : le bloc finally les supprime.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentExits_exceedingStock_neverOversell() throws Exception {
        final int rounds = 5;
        final int threads = 6;
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-MVT-CONC");
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            int expectedMovements = 0;
            for (int round = 0; round < rounds; round++) {
                // Remise du stock à 10 (0 au premier tour, 1 aux suivants)
                int refill = 10 - currentStockInDatabase(productId);
                stockMovementService.create(new StockMovementRequest(productId, MovementType.IN, refill, null), MAGASINIER);

                CountDownLatch start = new CountDownLatch(1);
                Callable<Boolean> exitOfThree = () -> {
                    start.await();
                    try {
                        stockMovementService.create(new StockMovementRequest(productId, MovementType.OUT, 3, null), MAGASINIER);
                        return true;
                    } catch (BusinessRuleException refused) {
                        return false;
                    }
                };
                List<Future<Boolean>> results = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    results.add(executor.submit(exitOfThree));
                }
                start.countDown();

                assertThat(succeededCount(results)).as("sorties acceptées au tour %d", round).isEqualTo(3);
                assertThat(currentStockInDatabase(productId)).as("stock après le tour %d", round).isEqualTo(1);
                expectedMovements += 1 + 3;
                Integer movements = jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM stock_movements WHERE product_id = ?", Integer.class, productId);
                assertThat(movements).isEqualTo(expectedMovements);
            }
        } finally {
            executor.shutdownNow();
            jdbcTemplate.update("DELETE FROM stock_movements WHERE product_id = ?", productId);
            jdbcTemplate.update("DELETE FROM products WHERE id = ?", productId);
        }
    }

    private int currentStockInDatabase(long productId) {
        return jdbcTemplate.queryForObject("SELECT current_stock FROM products WHERE id = ?", Integer.class, productId);
    }

    private static long succeededCount(List<Future<Boolean>> results) throws InterruptedException, ExecutionException {
        long succeeded = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                succeeded++;
            }
        }
        return succeeded;
    }

    private ResultActions createMovement(String bearer, String json) throws Exception {
        return mockMvc.perform(post("/api/stock-movements").header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    /** Vérifie le stock tel que l'expose l'API des produits. */
    private void assertProductStock(String bearer, long productId, int expectedStock) throws Exception {
        mockMvc.perform(get("/api/products/" + productId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentStock").value(expectedStock));
    }

    /** Crée un produit de test (stock initial 0) et renvoie son identifiant. */
    private long createProduct(String bearer, String sku) throws Exception {
        long supplierId = supplierIdByName(bearer, "Visserie Express");
        String body = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "%s", "name": "Produit de test", "unit": "pièce", "minThreshold": 2,
                                 "packSize": 1, "unitPrice": 1.00, "vatRate": 21, "leadTimeDays": 2, "supplierId": %d}
                                """.formatted(sku, supplierId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private static String movementJson(long productId, String type, int quantity) {
        return """
                {"productId": %d, "type": "%s", "quantity": %d, "reason": "Réception"}
                """.formatted(productId, type, quantity);
    }
}
