package be.makerhub.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.persistence.EntityManager;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import be.makerhub.IntegrationTest;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.order.OrderProposalService;
import be.makerhub.order.ProposalPreview;

/**
 * Paramètres de gestion par l'API, sur une vraie base : droits (lecture pour tous, modification par le responsable),
 * validation des bornes, auteur de la modification, et surtout application IMMÉDIATE des nouvelles valeurs
 * (prévisions, propositions, approbation des bons). Valeurs d'origine (migration V9) : 500,00 € / 7 j / 14 j / 1,50.
 * Fournisseur d'IA : contexte de test sans aucune clé, le fournisseur effectif est donc AI_PROVIDER (anthropic) ;
 * son changement effectif est testé avec de fausses clés dans AiProviderSettingIntegrationTest.
 * Chaque test est annulé à la fin (rollback) : les paramètres d'origine sont rétablis pour les autres tests.
 */
class AppSettingsIntegrationTest extends IntegrationTest {

    private static final String ROUTE_FORBIDDEN = "Accès refusé : droits insuffisants";
    private static final String CHOOSE_AI_PROVIDER =
            "Choisissez le fournisseur d'IA qui rédigera les réponses et les rapports.";

    @Autowired
    private OrderProposalService orderProposalService;

    @Autowired
    private ForecastService forecastService;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String storekeeper;
    private String responsible;

    @BeforeEach
    void logIn() throws Exception {
        storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
    }

    // ---------- Lecture ----------

    @Test
    void find_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/settings")).andExpect(status().isUnauthorized());
    }

    /** Les deux rôles lisent les valeurs d'origine, jamais modifiées : ni date ni auteur. */
    @Test
    void find_byBothRoles_returnsTheOriginalValues() throws Exception {
        for (String bearer : List.of(storekeeper, responsible)) {
            mockMvc.perform(get("/api/settings").header(HttpHeaders.AUTHORIZATION, bearer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.approvalThreshold").value(500.0))
                    .andExpect(jsonPath("$.orderMarginDays").value(7))
                    .andExpect(jsonPath("$.coverageDays").value(14))
                    .andExpect(jsonPath("$.unusualConsumptionRatio").value(1.5))
                    .andExpect(jsonPath("$.aiProvider").value("anthropic"))
                    .andExpect(jsonPath("$.updatedAt").value(nullValue()))
                    .andExpect(jsonPath("$.updatedByName").value(nullValue()));
        }
    }

    // ---------- Modification ----------

    @Test
    void update_byResponsible_returnsTheNewValuesWithTheAuthor_andEveryoneReadsThem() throws Exception {
        update(responsible, settingsJson("750", 10, 30, "2.25"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalThreshold").value(750.0))
                .andExpect(jsonPath("$.orderMarginDays").value(10))
                .andExpect(jsonPath("$.coverageDays").value(30))
                .andExpect(jsonPath("$.unusualConsumptionRatio").value(2.25))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedByName").value("Rita Responsable"));

        mockMvc.perform(get("/api/settings").header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalThreshold").value(750.0))
                .andExpect(jsonPath("$.coverageDays").value(30))
                .andExpect(jsonPath("$.updatedByName").value("Rita Responsable"));
    }

    @Test
    void update_byStorekeeper_returns403AndChangesNothing() throws Exception {
        update(storekeeper, settingsJson("750", 10, 30, "2.25"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ROUTE_FORBIDDEN));

        mockMvc.perform(get("/api/settings").header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(jsonPath("$.approvalThreshold").value(500.0))
                .andExpect(jsonPath("$.updatedByName").value(nullValue()));
    }

    /**
     * Bornes incluses (mêmes que la base) : 0 € / marge 0 / couverture 180 / coefficient 1,10, puis l'autre extrémité.
     * Sans flush(), l'UPDATE resterait dans le contexte JPA et serait annulé avec la transaction du test, sans jamais
     * passer par PostgreSQL : les CHECK de V9, la clé étrangère updated_by et la colonne updated_at ne seraient pas
     * exercés. clear() oblige ensuite à relire la ligne en base plutôt que dans le cache de JPA.
     */
    @Test
    void update_withValuesAtTheBounds_isWrittenToTheDatabase() throws Exception {
        update(responsible, settingsJson("0", 0, 180, "1.10")).andExpect(status().isOk());
        assertStoredSettings("0.00", 0, 180, "1.10");

        update(responsible, settingsJson("1000000", 60, 1, "5.00")).andExpect(status().isOk());
        assertStoredSettings("1000000.00", 60, 1, "5.00");
    }

    @Test
    void update_withValuesOutOfBounds_returns400WithAFrenchMessagePerField() throws Exception {
        update(responsible, settingsJson("1000000.01", 61, 0, "5.01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Données invalides"))
                .andExpect(jsonPath("$.fieldErrors", aMapWithSize(4)))
                .andExpect(jsonPath("$.fieldErrors.approvalThreshold")
                        .value("Le seuil d'approbation ne peut pas dépasser 1 000 000 €"))
                .andExpect(jsonPath("$.fieldErrors.orderMarginDays")
                        .value("La marge de commande ne peut pas dépasser 60 jours"))
                .andExpect(jsonPath("$.fieldErrors.coverageDays")
                        .value("La couverture doit être d'au moins 1 jour"))
                .andExpect(jsonPath("$.fieldErrors.unusualConsumptionRatio")
                        .value("Le coefficient de consommation inhabituelle ne peut pas dépasser 5,00"));

        update(responsible, settingsJson("-1", -1, 181, "1.09"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.approvalThreshold")
                        .value("Le seuil d'approbation ne peut pas être négatif"))
                .andExpect(jsonPath("$.fieldErrors.orderMarginDays")
                        .value("La marge de commande ne peut pas être négative"))
                .andExpect(jsonPath("$.fieldErrors.coverageDays")
                        .value("La couverture ne peut pas dépasser 180 jours"))
                .andExpect(jsonPath("$.fieldErrors.unusualConsumptionRatio")
                        .value("Le coefficient de consommation inhabituelle doit être d'au moins 1,10"));
    }

    @Test
    void update_withMoreThanTwoDecimals_returns400() throws Exception {
        update(responsible, settingsJson("500.001", 7, 14, "1.505"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.approvalThreshold")
                        .value("Le seuil d'approbation doit avoir au plus 2 décimales"))
                .andExpect(jsonPath("$.fieldErrors.unusualConsumptionRatio")
                        .value("Le coefficient de consommation inhabituelle doit avoir au plus 2 décimales"));
    }

    @Test
    void update_withMissingFields_returns400() throws Exception {
        update(responsible, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors", aMapWithSize(5)))
                .andExpect(jsonPath("$.fieldErrors.approvalThreshold").value("Le seuil d'approbation est obligatoire"))
                .andExpect(jsonPath("$.fieldErrors.orderMarginDays").value("La marge de commande est obligatoire"))
                .andExpect(jsonPath("$.fieldErrors.coverageDays").value("La couverture est obligatoire"))
                .andExpect(jsonPath("$.fieldErrors.unusualConsumptionRatio")
                        .value("Le coefficient de consommation inhabituelle est obligatoire"))
                .andExpect(jsonPath("$.fieldErrors.aiProvider").value(CHOOSE_AI_PROVIDER));
    }

    // ---------- Fournisseur d'IA ----------

    @Test
    void update_withBlankAiProvider_returns400() throws Exception {
        for (String blank : List.of("", "   ")) {
            update(responsible, settingsJson("500", 7, 14, "1.50", blank))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors", aMapWithSize(1)))
                    .andExpect(jsonPath("$.fieldErrors.aiProvider").value(CHOOSE_AI_PROVIDER));
        }
    }

    /** Vérifié par le service, mais même format que Bean Validation : message sous le champ. */
    @Test
    void update_withUnknownAiProvider_returns400() throws Exception {
        for (String unknown : List.of("openai", "Gemini", "ANTHROPIC")) {
            update(responsible, settingsJson("500", 7, 14, "1.50", unknown))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Données invalides"))
                    .andExpect(jsonPath("$.fieldErrors", aMapWithSize(1)))
                    .andExpect(jsonPath("$.fieldErrors.aiProvider").value("Fournisseur d'IA inconnu : valeurs "
                            + "possibles anthropic (Claude) ou google-genai (Gemini)."));
        }
    }

    /** Aucune clé dans les tests : Gemini ne peut pas être choisi, et rien n'est enregistré. */
    @Test
    void update_withProviderWithoutKey_returns400AndChangesNothing() throws Exception {
        update(responsible, settingsJson("750", 7, 14, "1.50", "google-genai"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.aiProvider").value(
                        "Gemini n'est pas disponible : sa clé API n'est pas installée. "
                        + "Demandez à l'administrateur de l'installation d'ajouter GEMINI_API_KEY "
                        + "dans la configuration du serveur, puis de redémarrer l'application."));

        mockMvc.perform(get("/api/settings").header(HttpHeaders.AUTHORIZATION, responsible))
                .andExpect(jsonPath("$.approvalThreshold").value(500.0))
                .andExpect(jsonPath("$.aiProvider").value("anthropic"))
                .andExpect(jsonPath("$.updatedByName").value(nullValue()));
    }

    /**
     * Le fournisseur affiché (anthropic) n'a pas de clé, mais il reste accepté : sinon, sans clé, le formulaire ne
     * pourrait plus être enregistré. Il n'est pas enregistré comme un choix (colonne toujours NULL).
     */
    @Test
    void update_withTheCurrentProviderWithoutKey_isAcceptedWithoutStoringIt() throws Exception {
        update(responsible, settingsJson("750", 7, 14, "1.50", "anthropic"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalThreshold").value(750.0))
                .andExpect(jsonPath("$.aiProvider").value("anthropic"));

        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("SELECT ai_provider FROM app_settings WHERE id = 1", String.class))
                .isNull();
    }

    // ---------- Application immédiate ----------

    /** Couverture 14 → 60 jours : les quantités proposées et leur justification changent dès l'appel suivant. */
    @Test
    void coverageChange_appliesImmediatelyToTheProposedQuantities() throws Exception {
        Map<Long, ProposalPreview> before = previewsByProduct();

        update(responsible, settingsJson("500", 7, 60, "1.50")).andExpect(status().isOk());

        Map<Long, ProposalPreview> after = previewsByProduct();
        // Même règle de statut (marge inchangée) : mêmes produits à réapprovisionner
        assertThat(after.keySet()).isEqualTo(before.keySet());
        assertThat(after.values()).allSatisfy(preview ->
                assertThat(preview.justification()).contains("+ couverture 60 j)"));
        assertThat(before.values()).allSatisfy(preview ->
                assertThat(preview.justification()).contains("+ couverture 14 j)"));
        // Couvrir plus longtemps ne réduit jamais une quantité, et l'augmente pour un produit consommé
        assertThat(after.values()).allSatisfy(preview -> assertThat(preview.proposedQuantity())
                .isGreaterThanOrEqualTo(before.get(preview.productId()).proposedQuantity()));
        assertThat(after.values()).anySatisfy(preview -> assertThat(preview.proposedQuantity())
                .isGreaterThan(before.get(preview.productId()).proposedQuantity()));
    }

    /** Marge 7 → 60 jours : des produits jusque-là OK passent « à commander » sans redémarrage. */
    @Test
    void orderMarginChange_appliesImmediatelyToTheForecasts() throws Exception {
        long notOkBefore = notOkForecastCount();

        update(responsible, settingsJson("500", 60, 14, "1.50")).andExpect(status().isOk());

        assertThat(notOkForecastCount()).isGreaterThan(notOkBefore);
    }

    /**
     * Coefficient 1,50 → 5,00 : les hausses inhabituelles du seed (profil fixe des 30 derniers jours) ne sont plus
     * signalées, sans redémarrage.
     */
    @Test
    void unusualConsumptionRatioRaised_appliesImmediatelyToTheForecasts() throws Exception {
        List<Long> unusualBefore = unusualProductIds();
        assertThat(unusualBefore).as("hausses inhabituelles du seed avec le coefficient 1,50").isNotEmpty();

        update(responsible, settingsJson("500", 7, 14, "5.00")).andExpect(status().isOk());

        assertThat(forecastService.findAll())
                .filteredOn(forecast -> unusualBefore.contains(forecast.productId()))
                .hasSameSizeAs(unusualBefore)
                .allSatisfy(forecast -> assertThat(forecast.unusualConsumption()).isFalse());
    }

    /** Seuil abaissé à 0 € : un bon de 235,00 €, validable juste avant, doit maintenant être approuvé (403). */
    @Test
    void thresholdLowered_storekeeperCanNoLongerValidate() throws Exception {
        long orderId = draftOfAtelierFournitures(100);
        detail(orderId).andExpect(jsonPath("$.approvalRequired").value(false));

        update(responsible, settingsJson("0", 7, 14, "1.50")).andExpect(status().isOk());

        detail(orderId)
                .andExpect(jsonPath("$.approvalThreshold").value(0.0))
                .andExpect(jsonPath("$.approvalRequired").value(true));
        action(storekeeper, orderId, "validate").andExpect(status().isForbidden());
        detail(orderId).andExpect(jsonPath("$.status").value("DRAFT"));
        action(storekeeper, orderId, "submit").andExpect(status().isOk());
    }

    /**
     * Seuil relevé au-dessus d'un bon déjà soumis : le bon reste à approuver, le responsable peut l'approuver
     * et le magasinier aurait pu le retirer.
     */
    @Test
    void thresholdRaised_pendingOrdersStayPending_andCanStillBeApprovedOrWithdrawn() throws Exception {
        long approvedId = draftOfAtelierFournitures(300);
        action(storekeeper, approvedId, "submit").andExpect(status().isOk());
        long withdrawnId = seedPendingOrderId();

        update(responsible, settingsJson("1000", 7, 14, "1.50")).andExpect(status().isOk());

        detail(approvedId)
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.approvalRequired").value(false));
        action(responsible, approvedId, "approve").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"));
        action(storekeeper, withdrawnId, "withdraw").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    // ---------- Outils ----------

    private ResultActions update(String bearer, String json) throws Exception {
        return mockMvc.perform(put("/api/settings").header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    /** Formulaire complet avec le fournisseur d'IA actuellement affiché (anthropic, toujours accepté). */
    private static String settingsJson(String threshold, int marginDays, int coverageDays, String ratio) {
        return settingsJson(threshold, marginDays, coverageDays, ratio, "anthropic");
    }

    private static String settingsJson(String threshold, int marginDays, int coverageDays, String ratio,
                                       String aiProvider) {
        return """
                {"approvalThreshold": %s, "orderMarginDays": %d, "coverageDays": %d, "unusualConsumptionRatio": %s,
                 "aiProvider": "%s"}
                """.formatted(threshold, marginDays, coverageDays, ratio, aiProvider);
    }

    /**
     * Relit la ligne en base après flush() + clear() : valeurs (CHECK de V9 respectés), auteur (clé étrangère
     * vers users) et date de modification réellement enregistrés par PostgreSQL.
     */
    private void assertStoredSettings(String threshold, int marginDays, int coverageDays, String ratio) {
        entityManager.flush();
        entityManager.clear();

        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT s.approval_threshold, s.order_margin_days, s.coverage_days, s.unusual_consumption_ratio,
                       s.updated_at, u.username
                FROM app_settings s JOIN users u ON u.id = s.updated_by
                WHERE s.id = 1""");
        assertThat((BigDecimal) row.get("approval_threshold")).isEqualByComparingTo(threshold);
        assertThat(row.get("order_margin_days")).isEqualTo(marginDays);
        assertThat(row.get("coverage_days")).isEqualTo(coverageDays);
        assertThat((BigDecimal) row.get("unusual_consumption_ratio")).isEqualByComparingTo(ratio);
        assertThat(row.get("updated_at")).isNotNull();
        assertThat(row.get("username")).isEqualTo(RESPONSABLE);

        // Même lecture par l'entité, chargée à nouveau depuis la base (contexte JPA vidé)
        AppSettings stored = entityManager.find(AppSettings.class, AppSettings.SINGLE_ROW_ID);
        assertThat(stored.getApprovalThreshold()).isEqualByComparingTo(threshold);
        assertThat(stored.getUnusualConsumptionRatio()).isEqualByComparingTo(ratio);
        assertThat(stored.getUpdatedAt()).isNotNull();
        assertThat(stored.getUpdatedBy().getUsername()).isEqualTo(RESPONSABLE);
    }

    private List<Long> unusualProductIds() {
        return forecastService.findAll().stream()
                .filter(ForecastResponse::unusualConsumption)
                .map(ForecastResponse::productId)
                .toList();
    }

    private Map<Long, ProposalPreview> previewsByProduct() {
        return orderProposalService.previewProposals().stream()
                .collect(Collectors.toMap(ProposalPreview::productId, Function.identity()));
    }

    private long notOkForecastCount() {
        return forecastService.findAll().stream()
                .filter(forecast -> forecast.status() != ForecastStatus.OK)
                .count();
    }

    /** Brouillon d'Atelier Fournitures (aucun bon en préparation dans le seed) : panneaux MDF à 2,35 €. */
    private long draftOfAtelierFournitures(int mdfQuantity) throws Exception {
        String body = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierIdByName(storekeeper, "Atelier Fournitures"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = ((Number) JsonPath.read(body, "$.id")).longValue();
        mockMvc.perform(post("/api/purchase-orders/%d/lines".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\": %d, \"quantity\": %d}".formatted(
                                productIdBySku(storekeeper, "CON-MDF-3MM"), mdfQuantity)))
                .andExpect(status().isCreated());
        return orderId;
    }

    /** Bon à approuver du seed (569,00 €, Matériaux Laser Wallonie). */
    private long seedPendingOrderId() throws Exception {
        String body = mockMvc.perform(get("/api/purchase-orders").param("status", "PENDING_APPROVAL")
                        .header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> orders = JsonPath.read(body, "$.content");
        return orders.stream()
                .filter(order -> "Matériaux Laser Wallonie".equals(order.get("supplierName")))
                .map(order -> ((Number) order.get("id")).longValue())
                .findFirst()
                .orElseThrow(() -> new AssertionError("Bon à approuver du seed introuvable"));
    }

    private ResultActions action(String bearer, long orderId, String action) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/%s".formatted(orderId, action))
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private ResultActions detail(long orderId) throws Exception {
        return mockMvc.perform(get("/api/purchase-orders/" + orderId).header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk());
    }
}
