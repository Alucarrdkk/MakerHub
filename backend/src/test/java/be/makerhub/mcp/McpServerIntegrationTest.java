package be.makerhub.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import be.makerhub.IntegrationTest;

/**
 * Serveur MCP sur les données de démonstration, en JSON-RPC sur /api/mcp comme le ferait un client externe :
 * jeton obligatoire, présentation du serveur, UN seul outil publié (aucun outil de l'assistant ne fuit) et
 * résultat calculé comme pour l'assistant (même ProductsToOrderFinder) : ESP32 critique, 15 pièces proposées.
 *
 * Protocole sans état (STATELESS) : chaque requête est autonome, aucun en-tête Mcp-Session-Id n'est nécessaire.
 */
class McpServerIntegrationTest extends IntegrationTest {

    private static final String MCP_ENDPOINT = "/api/mcp";
    /** Un client MCP « Streamable HTTP » accepte les deux formats de réponse. */
    private static final String MCP_ACCEPT = "application/json, text/event-stream";

    private String bearer;

    @BeforeEach
    void logIn() throws Exception {
        bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
    }

    @Test
    void withoutToken_isRefused() throws Exception {
        mockMvc.perform(post(MCP_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MCP_ACCEPT)
                        .content(request(1, "tools/list", "{}")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void initialize_presentsThePrevistockServerWithToolsOnly() throws Exception {
        String params = """
                {"protocolVersion": "2025-06-18", "capabilities": {},
                 "clientInfo": {"name": "test-client", "version": "1.0.0"}}
                """;

        call("initialize", params)
                .andExpect(jsonPath("$.result.serverInfo.name").value("previstock"))
                .andExpect(jsonPath("$.result.serverInfo.version").value("1.0.0"))
                .andExpect(jsonPath("$.result.capabilities.tools").exists())
                .andExpect(jsonPath("$.result.instructions").value(containsString("lecture seule")));
    }

    /** Garantie : seul getProductsToOrder est publié, jamais les 9 outils de l'assistant (dont prepareDraftOrder). */
    @Test
    void toolsList_exposesOnlyGetProductsToOrder() throws Exception {
        call("tools/list", "{}")
                .andExpect(jsonPath("$.result.tools.length()").value(1))
                .andExpect(jsonPath("$.result.tools[0].name").value("getProductsToOrder"))
                .andExpect(jsonPath("$.result.tools[0].description")
                        .value(startsWith("Lecture seule")));
    }

    /**
     * ESP32 (ElectroComposants) critique sur le profil de démo : 1 pièce par jour ouvré, stock 4, seuil 10,
     * délai 10 j, 10 pièces déjà en commande : ≈ 0,7 × (10 + 14) + 10 − 4 − 10, soit 12 à 14 selon le nombre de
     * jours ouvrés des 30 derniers jours, arrondi à 15 (conditionnement de 5) quel que soit le jour d'exécution.
     */
    @Test
    void toolsCall_returnsProductsToOrderWithTheProposedQuantity() throws Exception {
        List<Map<String, Object>> products = productsToOrder("{}");

        Map<String, Object> esp32 = productWithSku(products, "ELE-ESP32");
        assertThat(esp32.get("status")).isEqualTo("critique");
        assertThat(esp32.get("supplierName")).isEqualTo("ElectroComposants");
        assertThat(esp32.get("proposedQuantity")).isEqualTo(15);
        assertThat(products).extracting(product -> product.get("sku")).contains("FIL-TPU-RED");
    }

    @Test
    void toolsCall_withSupplierId_keepsOnlyItsProducts() throws Exception {
        long filamentsId = supplierIdByName(bearer, "Filaments Benelux");

        List<Map<String, Object>> products = productsToOrder("{\"supplierId\": " + filamentsId + "}");

        assertThat(products).isNotEmpty()
                .allSatisfy(product -> assertThat(product.get("supplierName")).isEqualTo("Filaments Benelux"));
        assertThat(products).extracting(product -> product.get("sku")).doesNotContain("ELE-ESP32");
    }

    // ---------- Outils de test ----------

    /** Appelle l'outil et relit son résultat JSON (le texte du premier contenu de la réponse MCP). */
    private List<Map<String, Object>> productsToOrder(String arguments) throws Exception {
        String body = call("tools/call", "{\"name\": \"getProductsToOrder\", \"arguments\": " + arguments + "}")
                .andExpect(jsonPath("$.result.isError").value(false))
                .andReturn().getResponse().getContentAsString();
        String toolResult = JsonPath.read(body, "$.result.content[0].text");
        return JsonPath.read(toolResult, "$.products");
    }

    private ResultActions call(String method, String params) throws Exception {
        return mockMvc.perform(post(MCP_ENDPOINT)
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MCP_ACCEPT)
                        .content(request(1, method, params)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jsonrpc").value("2.0"))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    private static String request(int id, String method, String params) {
        return """
                {"jsonrpc": "2.0", "id": %d, "method": "%s", "params": %s}
                """.formatted(id, method, params);
    }

    private static Map<String, Object> productWithSku(List<Map<String, Object>> products, String sku) {
        return products.stream()
                .filter(product -> sku.equals(product.get("sku")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Produit « " + sku + " » absent du résultat MCP"));
    }
}
