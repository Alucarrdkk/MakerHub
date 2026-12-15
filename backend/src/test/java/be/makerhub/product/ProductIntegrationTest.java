package be.makerhub.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.IntegrationTest;

/**
 * Produits : accès, données du seed (dont belowThreshold), recherche, CRUD complet,
 * stock non modifiable par l'API, validation et règles métier.
 */
class ProductIntegrationTest extends IntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void findAll_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/products"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void findAll_asMagasinier_returnsSeedProductsWithSupplierAndThresholdFlag() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/products").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                // Stock confortable : 12 bobines pour un seuil de 5
                .andExpect(jsonPath("$[?(@.sku == 'FIL-PLA-BLK')].supplierName").value(contains("Filaments Benelux")))
                .andExpect(jsonPath("$[?(@.sku == 'FIL-PLA-BLK')].belowThreshold").value(contains(false)))
                // Rupture : stock à 0
                .andExpect(jsonPath("$[?(@.sku == 'FIL-TPU-RED')].currentStock").value(contains(0)))
                .andExpect(jsonPath("$[?(@.sku == 'FIL-TPU-RED')].belowThreshold").value(contains(true)))
                // Exactement au seuil (3 pour un seuil de 3) : compte comme « à réapprovisionner »
                .andExpect(jsonPath("$[?(@.sku == 'CON-IPA-1L')].belowThreshold").value(contains(true)));
    }

    /**
     * Exécuté HORS de la transaction de test (NOT_SUPPORTED) : sinon cette transaction, ouverte pendant
     * tout le test, garderait la session Hibernate ouverte et masquerait une LazyInitializationException
     * (fournisseur lu dans le mapper après la fin de la transaction du service).
     * Ce test ne fait que lire : il ne laisse aucune donnée en base.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void findAllAndFindById_outsideTestTransaction_loadSupplierWithoutLazyError() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/products").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].supplierName").isNotEmpty());

        long id = productIdBySku(bearer, "ELE-ESP32");
        mockMvc.perform(get("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierName").value("ElectroComposants"));
    }

    @Test
    void findAll_withSearch_filtersOnSkuOrNameIgnoringCase() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        // « pla » trouve les deux PLA (référence et nom) et le « Plateau » (nom seulement), triés par nom
        mockMvc.perform(get("/api/products").param("search", "pla").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].sku").value(contains("FIL-PLA-WHT", "FIL-PLA-BLK", "CON-PEI-235")));

        // Recherche sur la référence uniquement
        mockMvc.perform(get("/api/products").param("search", "esp32").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sku").value("ELE-ESP32"));
    }

    @Test
    void crud_createReadUpdateDelete_withStockNeverChangedByApi() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Visserie Express");

        // currentStock envoyé quand même : il est ignoré, un nouveau produit démarre à 0
        String body = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("VIS-M5-20", supplierId).replace("{", "{\"currentStock\": 50, ")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.currentStock").value(0))
                .andExpect(jsonPath("$.belowThreshold").value(true))
                .andExpect(jsonPath("$.supplierId").value(supplierId))
                .andExpect(jsonPath("$.supplierName").value("Visserie Express"))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        mockMvc.perform(get("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("VIS-M5-20"));

        mockMvc.perform(put("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("VIS-M5-25", supplierId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("VIS-M5-25"))
                .andExpect(jsonPath("$.currentStock").value(0));

        mockMvc.perform(delete("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound());
    }

    @Test
    void create_withInvalidData_returns400WithFieldErrors() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);

        mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "", "name": "", "unit": "", "minThreshold": -1, "packSize": 0,
                                 "unitPrice": 1.234, "supplierId": null}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.sku").exists())
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.unit").exists())
                .andExpect(jsonPath("$.fieldErrors.minThreshold").exists())
                .andExpect(jsonPath("$.fieldErrors.packSize").exists())
                .andExpect(jsonPath("$.fieldErrors.unitPrice").exists())
                .andExpect(jsonPath("$.fieldErrors.vatRate").value("Le taux de TVA est obligatoire"))
                .andExpect(jsonPath("$.fieldErrors.leadTimeDays").value("Le délai de livraison est obligatoire"))
                .andExpect(jsonPath("$.fieldErrors.supplierId").exists());
    }

    /** Seuls les taux belges (0, 6, 12, 21 %) sont acceptés : 19 % n'existe pas en Belgique. */
    @Test
    void create_withUnknownVatRate_returns400() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Visserie Express");

        mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("VIS-TVA-19", supplierId).replace("\"vatRate\": 21", "\"vatRate\": 19")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.vatRate").value("Taux de TVA invalide : 0, 6, 12 ou 21 %"));
    }

    /** Un taux réduit est enregistré, renvoyé, puis modifiable comme le reste de la fiche. */
    @Test
    void createAndUpdate_withReducedVatRate_storesAndReturnsIt() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Visserie Express");

        String body = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("VIS-TVA-06", supplierId).replace("\"vatRate\": 21", "\"vatRate\": 6")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vatRate").value(6))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        assertThat(jdbcTemplate.queryForObject("SELECT vat_rate FROM products WHERE id = ?", Integer.class, id))
                .isEqualTo(6);

        mockMvc.perform(put("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("VIS-TVA-06", supplierId).replace("\"vatRate\": 21", "\"vatRate\": 12")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vatRate").value(12));
    }

    /** Produits du jeu de démonstration, insérés sans taux : ils reçoivent le taux normal (DEFAULT 21, V12). */
    @Test
    void findById_onDemoProduct_hasStandardVatRate() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/products/" + productIdBySku(bearer, "ELE-ESP32")).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vatRate").value(21));
    }

    /** Délai obligatoire, entre 0 et 365 jours (mêmes bornes que la contrainte ck_products_lead_time_days, V13). */
    @Test
    void create_withMissingOrOutOfRangeLeadTime_returns400() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Visserie Express");
        String valid = productJson("VIS-DEL-01", supplierId);

        mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(valid.replace("\"leadTimeDays\": 2, ", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.leadTimeDays").value("Le délai de livraison est obligatoire"));
        for (String invalid : new String[] {"-1", "366"}) {
            mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(valid.replace("\"leadTimeDays\": 2", "\"leadTimeDays\": " + invalid)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.leadTimeDays")
                            .value("Le délai doit être compris entre 0 et 365 jours"));
        }
    }

    /**
     * Le délai du produit est enregistré tel quel, même s'il diffère du délai habituel du fournisseur (2 jours
     * chez Visserie Express), puis modifiable comme le reste de la fiche ; les bornes 0 et 365 sont acceptées.
     */
    @Test
    void createAndUpdate_withOwnLeadTime_storesAndReturnsIt() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Visserie Express");

        String body = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("VIS-DEL-02", supplierId).replace("\"leadTimeDays\": 2", "\"leadTimeDays\": 365")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.leadTimeDays").value(365))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        assertThat(jdbcTemplate.queryForObject("SELECT lead_time_days FROM products WHERE id = ?", Integer.class, id))
                .isEqualTo(365);

        mockMvc.perform(put("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("VIS-DEL-02", supplierId).replace("\"leadTimeDays\": 2", "\"leadTimeDays\": 0")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leadTimeDays").value(0));
    }

    /** Produits du jeu de démonstration : leur délai est celui de leur fournisseur (seed et migration V13). */
    @Test
    void findById_onDemoProduct_hasTheLeadTimeOfItsSupplier() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/products/" + productIdBySku(bearer, "ELE-ESP32")).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leadTimeDays").value(10));
    }

    @Test
    void create_withThresholdOrPackSizeAboveLimit_returns400() throws Exception {
        // Au-delà d'un million, ces valeurs feraient déborder le calcul de la quantité proposée
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");

        mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "BIG-001", "name": "Produit démesuré", "unit": "pièce",
                                 "minThreshold": 1000001, "packSize": 1000001, "unitPrice": 1, "vatRate": 21, "leadTimeDays": 2, "supplierId": %d}
                                """.formatted(supplierId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.minThreshold").value("Le seuil minimum ne peut pas dépasser 1 000 000"))
                .andExpect(jsonPath("$.fieldErrors.packSize").value("Le conditionnement ne peut pas dépasser 1 000 000"));
    }

    @Test
    void create_withThresholdAndPackSizeAtLimit_returns201() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");

        mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "BIG-002", "name": "Produit à la limite", "unit": "pièce",
                                 "minThreshold": 1000000, "packSize": 1000000, "unitPrice": 1, "vatRate": 21, "leadTimeDays": 2, "supplierId": %d}
                                """.formatted(supplierId)))
                .andExpect(status().isCreated());
    }

    @Test
    void create_withExistingSku_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");

        mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("FIL-PLA-BLK", supplierId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Un produit porte déjà cette référence"));
    }

    @Test
    void create_withExistingSkuInOtherCaseAndWithSpaces_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");

        mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("  fil-pla-blk ", supplierId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Un produit porte déjà cette référence"));
    }

    @Test
    void update_withSkuOfAnotherProduct_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long id = productIdBySku(bearer, "FIL-PLA-WHT");
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");

        mockMvc.perform(put("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("FIL-PLA-BLK", supplierId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Un produit porte déjà cette référence"));
    }

    @Test
    void update_keepingOwnSku_returns200() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long id = productIdBySku(bearer, "FIL-PLA-BLK");
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");

        mockMvc.perform(put("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("FIL-PLA-BLK", supplierId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("FIL-PLA-BLK"))
                .andExpect(jsonPath("$.name").value("Vis CHC M5"))
                // Le stock du seed (12) est conservé : le PUT ne touche pas au stock
                .andExpect(jsonPath("$.currentStock").value(12));
    }

    @Test
    void update_withUnknownId_returns404() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");

        mockMvc.perform(put("/api/products/999999").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("NEW-001", supplierId)))
                .andExpect(status().isNotFound());
    }

    /**
     * Protection du stock : le produit est d'abord chargé (il reste en mémoire dans la session Hibernate
     * avec un stock à 0), puis le stock change directement en base, comme le ferait un mouvement de stock
     * concurrent. Le PUT ne doit pas réécrire l'ancienne valeur (colonne current_stock non modifiable).
     */
    @Test
    void update_doesNotOverwriteStockChangedMeanwhile() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Visserie Express");
        String body = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("VIS-M5-20", supplierId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        jdbcTemplate.update("UPDATE products SET current_stock = 42 WHERE id = ?", id);

        mockMvc.perform(put("/api/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("VIS-M5-25", supplierId)))
                .andExpect(status().isOk());
        // La transaction de test n'est jamais validée : on force l'envoi de l'UPDATE d'Hibernate avant de relire
        entityManager.flush();

        Integer stockInDatabase = jdbcTemplate.queryForObject(
                "SELECT current_stock FROM products WHERE id = ?", Integer.class, id);
        assertThat(stockInDatabase).isEqualTo(42);
        String skuInDatabase = jdbcTemplate.queryForObject("SELECT sku FROM products WHERE id = ?", String.class, id);
        assertThat(skuInDatabase).isEqualTo("VIS-M5-25");
    }

    @Test
    void create_withUnknownSupplier_returns404() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("NEW-001", 999999)))
                .andExpect(status().isNotFound());
    }

    private static String productJson(String sku, long supplierId) {
        return """
                {"sku": "%s", "name": "Vis CHC M5", "unit": "pièce", "minThreshold": 100,
                 "packSize": 50, "unitPrice": 0.18, "vatRate": 21, "leadTimeDays": 2, "supplierId": %d}
                """.formatted(sku, supplierId);
    }
}
