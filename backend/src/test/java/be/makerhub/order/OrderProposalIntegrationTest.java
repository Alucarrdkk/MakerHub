package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import be.makerhub.IntegrationTest;

/**
 * Génération des propositions sur les données de démonstration.
 *
 * Repères du seed : ESP32 (ElectroComposants) est critique avec 10 pièces déjà en commande (bon validé en retard) ;
 * les vis M4 (Visserie Express) sont à commander, mais les 200 déjà en commande couvrent le besoin ;
 * le TPU rouge (Filaments Benelux) est en rupture. Les valeurs exactes dépendant du jour d'exécution,
 * les tests vérifient les règles (conditionnement, regroupement, déduction, absence de doublon, produits déjà
 * prévus dans un bon à approuver).
 */
class OrderProposalIntegrationTest extends IntegrationTest {

    @Test
    void generate_onDemoData_createsOneDraftPerSupplierWithJustifiedPackMultiples() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        String body = generate(bearer);

        List<Map<String, Object>> orders = JsonPath.read(body, "$.orders");
        assertThat(orders).isNotEmpty();
        assertThat(orders).extracting(order -> order.get("status")).containsOnly("DRAFT");
        // Un seul bon par fournisseur
        List<Object> supplierNames = orders.stream().map(order -> order.get("supplierName")).toList();
        assertThat(supplierNames).doesNotHaveDuplicates()
                .contains("Filaments Benelux", "ElectroComposants");

        List<Map<String, Object>> lines = linesOf(bearer, orders);
        assertThat(lines).hasSize((Integer) JsonPath.read(body, "$.createdLineCount"));
        for (Map<String, Object> line : lines) {
            int quantity = (Integer) line.get("quantityOrdered");
            int packSize = (Integer) line.get("packSize");
            assertThat(quantity).as("quantité de %s", line.get("sku")).isPositive();
            assertThat(quantity % packSize).as("%s multiple du conditionnement", line.get("sku")).isZero();
            assertThat((String) line.get("justification")).startsWith("Consommation moyenne ")
                    .contains("couverture 14 j", "(conditionnement de " + packSize + ").");
        }
        // Rupture de stock : forcément proposé
        assertThat(lines).extracting(line -> line.get("sku")).contains("FIL-TPU-RED");
    }

    @Test
    void generate_deductsQuantitiesAlreadyOnOrder() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        List<Map<String, Object>> lines = linesOf(bearer, JsonPath.read(generate(bearer), "$.orders"));

        Map<String, Object> esp32 = lineOf(lines, "ELE-ESP32");
        assertThat((String) esp32.get("justification")).contains("− déjà en commande 10 ;");
        // Les vis M4 sont « à commander », mais les 200 vis du bon en cours couvrent le besoin
        assertThat(lines).extracting(line -> line.get("sku")).doesNotContain("VIS-M4-16");
    }

    @Test
    void generate_twice_createsNoDuplicate() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        generate(bearer);
        int draftsAfterFirstRun = draftCount(bearer);

        mockMvc.perform(post("/api/purchase-orders/proposals").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders").isEmpty())
                .andExpect(jsonPath("$.createdLineCount").value(0));
        assertThat(draftCount(bearer)).isEqualTo(draftsAfterFirstRun);
    }

    /**
     * Brouillon existant de Filaments Benelux contenant déjà le TPU rouge (saisi à la main, quantité 1) :
     * la génération complète CE brouillon avec les autres produits et laisse la ligne du TPU intacte.
     */
    @Test
    void generate_completesExistingDraftAndKeepsProductsAlreadyInIt() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String created = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierIdByName(bearer, "Filaments Benelux"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long draftId = ((Number) JsonPath.read(created, "$.id")).longValue();
        mockMvc.perform(post("/api/purchase-orders/%d/lines".formatted(draftId)).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\": %d, \"quantity\": 1}".formatted(productIdBySku(bearer, "FIL-TPU-RED"))))
                .andExpect(status().isCreated());

        List<Map<String, Object>> orders = JsonPath.read(generate(bearer), "$.orders");

        Map<String, Object> filaments = orders.stream()
                .filter(order -> "Filaments Benelux".equals(order.get("supplierName")))
                .findFirst().orElseThrow();
        assertThat(((Number) filaments.get("id")).longValue()).isEqualTo(draftId);
        List<Map<String, Object>> lines = linesOf(bearer, List.of(filaments));
        Map<String, Object> tpu = lineOf(lines, "FIL-TPU-RED");
        assertThat(tpu.get("quantityOrdered")).isEqualTo(1);
        assertThat(tpu.get("justification")).isNull();
        // Le PLA blanc, sous son seuil, a été ajouté au même brouillon
        assertThat((String) lineOf(lines, "FIL-PLA-WHT").get("justification")).isNotBlank();
    }

    // ---------- Bons à approuver ----------

    /**
     * Bon à approuver de Filaments Benelux contenant le TPU rouge (en rupture, 20 × 34,00 € = 680,00 €) :
     * la génération ignore le TPU, ne complète PAS le bon à approuver et crée un NOUVEAU brouillon pour les
     * autres produits du fournisseur (le PLA blanc, sous son seuil).
     */
    @Test
    void generate_ignoresProductsOfAPendingOrder_andCreatesANewDraftForTheOthers() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long pendingId = pendingOrderOfRedTpu(bearer);

        List<Map<String, Object>> orders = JsonPath.read(generate(bearer), "$.orders");

        Map<String, Object> filaments = orders.stream()
                .filter(order -> "Filaments Benelux".equals(order.get("supplierName")))
                .findFirst().orElseThrow(() -> new AssertionError("Aucun brouillon pour Filaments Benelux"));
        assertThat(((Number) filaments.get("id")).longValue()).isNotEqualTo(pendingId);
        assertThat(filaments.get("status")).isEqualTo("DRAFT");
        List<Map<String, Object>> lines = linesOf(bearer, orders);
        assertThat(lines).extracting(line -> line.get("sku")).doesNotContain("FIL-TPU-RED").contains("FIL-PLA-WHT");

        // Le bon à approuver est resté tel quel : même statut, une seule ligne
        String pending = mockMvc.perform(get("/api/purchase-orders/" + pendingId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.lineCount").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(pending, "$.lines[0].quantityOrdered")).isEqualTo(20);
    }

    /** Seed : BOI-PEU-3MM (sous son seuil) figure dans le bon à approuver de démo : la génération ne le propose pas. */
    @Test
    void generate_neverProposesTheProductOfTheDemoPendingOrder() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        List<Map<String, Object>> lines = linesOf(bearer, JsonPath.read(generate(bearer), "$.orders"));

        assertThat(lines).extracting(line -> line.get("sku")).doesNotContain("BOI-PEU-3MM", "ACR-3MM-CLR");
    }

    /** Bon de Filaments Benelux : 20 TPU rouges à 34,00 € = 680,00 €, soumis à approbation ; renvoie son id. */
    private long pendingOrderOfRedTpu(String bearer) throws Exception {
        String created = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierIdByName(bearer, "Filaments Benelux"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = ((Number) JsonPath.read(created, "$.id")).longValue();
        mockMvc.perform(post("/api/purchase-orders/%d/lines".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\": %d, \"quantity\": 20}".formatted(productIdBySku(bearer, "FIL-TPU-RED"))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/purchase-orders/%d/submit".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));
        return orderId;
    }

    private String generate(String bearer) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/proposals").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private int draftCount(String bearer) throws Exception {
        String body = mockMvc.perform(get("/api/purchase-orders").param("status", "DRAFT")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // totalElements : nombre total de brouillons, quelle que soit la taille de la page
        return JsonPath.<Integer>read(body, "$.totalElements");
    }

    /** Toutes les lignes des bons donnés, lues dans leur détail. */
    private List<Map<String, Object>> linesOf(String bearer, List<Map<String, Object>> orders) throws Exception {
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> order : orders) {
            String detail = mockMvc.perform(get("/api/purchase-orders/" + order.get("id"))
                            .header(HttpHeaders.AUTHORIZATION, bearer))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            lines.addAll(JsonPath.read(detail, "$.lines"));
        }
        return lines;
    }

    private static Map<String, Object> lineOf(List<Map<String, Object>> lines, String sku) {
        return lines.stream()
                .filter(line -> sku.equals(line.get("sku")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Aucune ligne proposée pour « " + sku + " »"));
    }
}
