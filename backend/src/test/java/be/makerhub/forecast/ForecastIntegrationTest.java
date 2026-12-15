package be.makerhub.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import be.makerhub.IntegrationTest;

/**
 * Prévisions sur une vraie base : sécurité, requête agrégée des sorties (fenêtres de 30 et 7 jours,
 * entrées ignorées), format JSON, tri par urgence et cohérence avec les données de démonstration.
 *
 * L'API date chaque mouvement à l'instant présent : pour construire un historique sur plusieurs semaines,
 * les mouvements de test sont donc insérés directement en SQL, avec la date (created_at) voulue.
 */
class ForecastIntegrationTest extends IntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    // Même horloge que l'application : « aujourd'hui » est calculé dans le fuseau de l'atelier
    @Autowired
    private Clock clock;

    @Test
    void findAllAndFindOne_withoutToken_return401() throws Exception {
        mockMvc.perform(get("/api/forecasts"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/forecasts/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void findOne_withUnknownProduct_returns404() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/forecasts/999999").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Produit introuvable (id 999999)"));
    }

    /**
     * Historique choisi (fournisseur « Visserie Express », délai 2 jours) :
     * sorties de 15 il y a 20 jours et de 6 il y a 3 jours, stock actuel 69.
     * Moyenne = 21 ÷ 30 = 0,7 ; récente = 6 ÷ 7 = 0,857 ; jours = 69 ÷ 0,7 = 98,57 (affiché 98,5).
     */
    @Test
    void findOne_returnsEveryFieldComputedFromDatedMovements() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long productId = createProduct(bearer, "TST-FCT-01");
        insertMovement(productId, "IN", 90, 90, 25);
        insertMovement(productId, "OUT", 15, 75, 20);
        insertMovement(productId, "OUT", 6, 69, 3);
        setCurrentStock(productId, 69);

        mockMvc.perform(get("/api/forecasts/" + productId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(productId))
                .andExpect(jsonPath("$.sku").value("TST-FCT-01"))
                .andExpect(jsonPath("$.name").value("Produit de prévision"))
                .andExpect(jsonPath("$.unit").value("pièce"))
                .andExpect(jsonPath("$.currentStock").value(69))
                .andExpect(jsonPath("$.minThreshold").value(10))
                .andExpect(jsonPath("$.supplierName").value("Visserie Express"))
                .andExpect(jsonPath("$.leadTimeDays").value(2))
                .andExpect(jsonPath("$.averageDailyConsumption").value(0.7))
                .andExpect(jsonPath("$.recentDailyConsumption").value(0.86))
                // 98,57 tronqué au dixième (vers le bas), cohérent avec la date à + 98 jours
                .andExpect(jsonPath("$.daysUntilStockout").value(98.5))
                // Date au format "YYYY-MM-DD" : aujourd'hui + 98 jours entiers
                .andExpect(jsonPath("$.estimatedStockoutDate").value(LocalDate.now(clock).plusDays(98).toString()))
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.unusualConsumption").value(false));
    }

    @Test
    void findOne_ignoresOutflowsOlderThan30Days() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-FCT-02");
        insertMovement(productId, "IN", 100, 100, 40);
        // 31 jours : juste en dehors de la fenêtre de 30 jours
        insertMovement(productId, "OUT", 50, 50, 31);
        setCurrentStock(productId, 50);

        mockMvc.perform(get("/api/forecasts/" + productId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averageDailyConsumption").value(0.0))
                .andExpect(jsonPath("$.recentDailyConsumption").value(0.0))
                .andExpect(jsonPath("$.daysUntilStockout").isEmpty())
                .andExpect(jsonPath("$.estimatedStockoutDate").isEmpty())
                .andExpect(jsonPath("$.status").value("OK"));
    }

    @Test
    void findOne_ignoresEntries() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-FCT-03");
        // Entrées récentes, dans les deux fenêtres : elles ne sont pas une consommation
        insertMovement(productId, "IN", 30, 30, 10);
        insertMovement(productId, "IN", 20, 50, 2);
        setCurrentStock(productId, 50);

        mockMvc.perform(get("/api/forecasts/" + productId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averageDailyConsumption").value(0.0))
                .andExpect(jsonPath("$.recentDailyConsumption").value(0.0))
                .andExpect(jsonPath("$.daysUntilStockout").isEmpty());
    }

    /** Stock 0 : rupture aujourd'hui, statut le plus grave, et le produit arrive en tête de liste. */
    @Test
    void findAll_putsOutOfStockProductFirstAndSortsByUrgency() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        // Nom commençant par « 0 » : placé avant les produits du seed également en rupture (tri par nom à égalité)
        long productId = createProduct(bearer, "TST-FCT-04", "0 - Produit vide");
        insertMovement(productId, "IN", 5, 5, 10);
        insertMovement(productId, "OUT", 5, 0, 1);

        String body = mockMvc.perform(get("/api/forecasts").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].productId").value(productId))
                .andExpect(jsonPath("$[0].status").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$[0].daysUntilStockout").value(0.0))
                .andExpect(jsonPath("$[0].estimatedStockoutDate").value(LocalDate.now(clock).toString()))
                .andReturn().getResponse().getContentAsString();

        assertSortedByUrgency(JsonPath.read(body, "$"));
    }

    /**
     * Le seed est conçu pour couvrir chaque cas de la prévision. On vérifie la présence de chaque statut
     * (et d'une situation inhabituelle) plutôt que des valeurs exactes, qui dépendent du jour d'exécution.
     */
    @Test
    void findAll_onDemoData_coversEveryStatusAndAnUnusualConsumption() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        String body = mockMvc.perform(get("/api/forecasts").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<String> statuses = JsonPath.read(body, "$[*].status");
        assertThat(statuses).contains("OUT_OF_STOCK", "CRITICAL", "TO_ORDER", "OK");
        List<Boolean> unusual = JsonPath.read(body, "$[*].unusualConsumption");
        assertThat(unusual).contains(true);
        assertSortedByUrgency(JsonPath.read(body, "$"));
    }

    /**
     * Vérifie l'ordre de toute la liste : statut du plus grave au moins grave, puis jours avant rupture
     * croissants (null en dernier), puis nom.
     */
    private static void assertSortedByUrgency(List<Map<String, Object>> forecasts) {
        for (int i = 1; i < forecasts.size(); i++) {
            Map<String, Object> previous = forecasts.get(i - 1);
            Map<String, Object> current = forecasts.get(i);
            assertThat(compareUrgency(previous, current))
                    .as("%s doit précéder %s", previous.get("sku"), current.get("sku"))
                    .isLessThanOrEqualTo(0);
        }
    }

    private static int compareUrgency(Map<String, Object> first, Map<String, Object> second) {
        int byStatus = ForecastStatus.valueOf((String) first.get("status"))
                .compareTo(ForecastStatus.valueOf((String) second.get("status")));
        if (byStatus != 0) {
            return byStatus;
        }
        Number firstDays = (Number) first.get("daysUntilStockout");
        Number secondDays = (Number) second.get("daysUntilStockout");
        if (firstDays == null || secondDays == null) {
            // null (aucune rupture prévisible) en dernier
            return Boolean.compare(firstDays == null, secondDays == null);
        }
        int byDays = Double.compare(firstDays.doubleValue(), secondDays.doubleValue());
        return byDays != 0 ? byDays : ((String) first.get("name")).compareTo((String) second.get("name"));
    }

    /** Insère un mouvement daté d'il y a {@code daysAgo} jours (l'API, elle, date toujours à l'instant présent). */
    private void insertMovement(long productId, String type, int quantity, int stockAfter, int daysAgo) {
        Instant createdAt = Instant.now().minus(daysAgo, ChronoUnit.DAYS);
        jdbcTemplate.update("""
                INSERT INTO stock_movements (product_id, type, quantity, stock_after, reason, created_at)
                VALUES (?, ?, ?, ?, 'Historique de test', ?)
                """, productId, type, quantity, stockAfter, Timestamp.from(createdAt));
    }

    /**
     * Aligne le stock sur l'historique inséré en SQL. Le produit créé par l'API est encore en mémoire
     * dans la session Hibernate du test (avec un stock à 0) : clear() l'oublie, pour qu'il soit relu en base.
     */
    private void setCurrentStock(long productId, int stock) {
        jdbcTemplate.update("UPDATE products SET current_stock = ? WHERE id = ?", stock, productId);
        entityManager.clear();
    }

    private long createProduct(String bearer, String sku) throws Exception {
        return createProduct(bearer, sku, "Produit de prévision");
    }

    /** Crée un produit de test (stock initial 0, seuil 10) chez « Visserie Express » et renvoie son identifiant. */
    private long createProduct(String bearer, String sku, String name) throws Exception {
        long supplierId = supplierIdByName(bearer, "Visserie Express");
        String body = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "%s", "name": "%s", "unit": "pièce", "minThreshold": 10,
                                 "packSize": 1, "unitPrice": 1.00, "vatRate": 21, "leadTimeDays": 2, "supplierId": %d}
                                """.formatted(sku, name, supplierId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }
}
