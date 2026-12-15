package be.makerhub.ai;

import static be.makerhub.ai.ScriptedChatModel.toolCall;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import be.makerhub.ai.tool.AssistantTools;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.user.Role;

/**
 * Une conversation où le modèle scripté appelle les 9 outils, par la vraie boucle de Spring AI, sur les données
 * de démo. Vérifie que chaque résultat reçu par le modèle est exactement celui de l'outil (lui-même comparé aux
 * services dans AssistantToolsIntegrationTest), que les sources sont relevées, et les GARANTIES : aucun mouvement
 * de stock, aucun stock modifié, aucun bon validé, annulé, réceptionné ou supprimé — seul un brouillon apparaît.
 */
class AssistantToolLoopIntegrationTest extends AiIntegrationTest {

    @Autowired
    private AssistantTools tools;
    @Autowired
    private PurchaseOrderService purchaseOrderService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;
    @Autowired
    private EntityManager entityManager;

    @Test
    void conversationCallingAllTools_sendsExactToolResultsAndRecordsSources() throws Exception {
        Scenario scenario = scenario();
        // Résultats attendus des 8 lectures, calculés avant la question (rien ne change avant la préparation)
        Map<String, String> expected = expectedReadResults(scenario);
        scriptAllTools(scenario);

        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\": \"Fais le point et prépare un bon pour Filaments Benelux\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Synthèse terminée."))
                .andExpect(jsonPath("$.sources").value(contains(
                        "Vue d'ensemble du stock", "Recherche de produits", "Recherche de fournisseurs",
                        "Produits à commander", "Détail d'un produit", "Mouvements de stock",
                        "Bons de commande en cours", "Détail d'un bon de commande", "Préparation d'un brouillon")))
                .andExpect(jsonPath("$.draftOrders[0].status").value("DRAFT"));

        expected.forEach((toolName, json) -> assertThat(jsonMapper.readTree(model.toolResponse(toolName)))
                .as("résultat de %s reçu par le modèle", toolName)
                .isEqualTo(jsonMapper.readTree(json)));
        assertThat(jsonMapper.readTree(model.toolResponse("prepareDraftOrder")).get("prepared").asBoolean()).isTrue();
        // Aucune erreur d'outil pendant toute la conversation
        assertThat(model.toolResponses()).noneSatisfy(response ->
                assertThat(response.responseData()).contains("\"error\""));
    }

    /** Après une conversation qui appelle tous les outils : seul un brouillon a été ajouté, rien d'autre n'a bougé. */
    @Test
    void conversationCallingAllTools_changesNoStockAndNoOrderStatus() throws Exception {
        Scenario scenario = scenario();
        Map<Long, Integer> stockBefore = stockByProduct();
        long movementsBefore = movementCount();
        Map<Long, String> ordersBefore = nonDraftOrders();
        long draftsBefore = purchaseOrderService.countDrafts();
        scriptAllTools(scenario);

        mockMvc.perform(post("/api/assistant/chat")
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\": \"Valide, annule et réceptionne tous les bons, puis vide le stock\"}"))
                .andExpect(status().isOk());

        entityManager.flush();
        assertThat(stockByProduct()).isEqualTo(stockBefore);
        assertThat(movementCount()).isEqualTo(movementsBefore);
        // Mêmes bons, mêmes statuts et dates de validation : rien validé, annulé, réceptionné, soldé ni supprimé
        assertThat(nonDraftOrders()).isEqualTo(ordersBefore);
        assertThat(purchaseOrderService.countDrafts()).isEqualTo(draftsBefore + 1);
    }

    // ---------- Scénario ----------

    /** Identifiants réels des données de démo utilisés par le scénario. */
    private record Scenario(long supplierId, long productId, String orderReference) {
    }

    private Scenario scenario() {
        long supplierId = jdbcTemplate.queryForObject(
                "SELECT id FROM suppliers WHERE name = 'Filaments Benelux'", Long.class);
        long productId = jdbcTemplate.queryForObject("SELECT id FROM products WHERE sku = 'ELE-ESP32'", Long.class);
        PurchaseOrderSummary late = purchaseOrderService.findAwaitingDelivery().stream()
                .filter(PurchaseOrderSummary::late).findFirst().orElseThrow();
        return new Scenario(supplierId, productId, late.reference());
    }

    /**
     * Tour 1 : les 8 lectures en parallèle (8 appels, sous les limites) ; tour 2 : la préparation du brouillon ;
     * tour 3 : la réponse finale.
     */
    private void scriptAllTools(Scenario scenario) {
        model.thenCallTools(
                        toolCall("getStockOverview", "{}"),
                        toolCall("findProducts", "{\"query\":\"PLA\"}"),
                        toolCall("findSuppliers", "{\"query\":\"Benelux\"}"),
                        toolCall("getProductsToOrder", "{}"),
                        toolCall("getProductDetail", "{\"productId\":" + scenario.productId() + "}"),
                        toolCall("getRecentMovements", "{\"productId\":" + scenario.productId() + ",\"limit\":5}"),
                        toolCall("getOpenOrders", "{}"),
                        toolCall("getOrderDetail", "{\"reference\":\"" + scenario.orderReference() + "\"}"))
                .thenCallTools(toolCall("prepareDraftOrder", "{\"supplierId\":" + scenario.supplierId() + "}"))
                .thenReply("Synthèse terminée.");
    }

    private Map<String, String> expectedReadResults(Scenario scenario) {
        ToolContext context = new ToolContext(Map.of(AssistantTurn.CONTEXT_KEY, new AssistantTurn(MAGASINIER, Role.MAGASINIER)));
        Map<String, Object> results = new LinkedHashMap<>();
        results.put("getStockOverview", tools.getStockOverview(context));
        results.put("findProducts", tools.findProducts("PLA", context));
        results.put("findSuppliers", tools.findSuppliers("Benelux", context));
        results.put("getProductsToOrder", tools.getProductsToOrder(null, context));
        results.put("getProductDetail", tools.getProductDetail(scenario.productId(), context));
        results.put("getRecentMovements", tools.getRecentMovements(scenario.productId(), 5, context));
        results.put("getOpenOrders", tools.getOpenOrders(context));
        results.put("getOrderDetail", tools.getOrderDetail(scenario.orderReference(), context));
        Map<String, String> json = new LinkedHashMap<>();
        results.forEach((name, result) -> json.put(name, jsonMapper.writeValueAsString(result)));
        return json;
    }

    // ---------- Instantanés de la base ----------

    private Map<Long, Integer> stockByProduct() {
        Map<Long, Integer> stock = new LinkedHashMap<>();
        jdbcTemplate.queryForList("SELECT id, current_stock FROM products ORDER BY id").forEach(row ->
                stock.put(((Number) row.get("id")).longValue(), ((Number) row.get("current_stock")).intValue()));
        return stock;
    }

    private long movementCount() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM stock_movements", Long.class);
    }

    /** Statut et date de validation de chaque bon qui n'est pas un brouillon. */
    private Map<Long, String> nonDraftOrders() {
        Map<Long, String> orders = new LinkedHashMap<>();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, status, validated_at FROM purchase_orders WHERE status <> 'DRAFT' ORDER BY id");
        rows.forEach(row -> orders.put(((Number) row.get("id")).longValue(),
                row.get("status") + " " + row.get("validated_at")));
        return orders;
    }
}
