package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.IntegrationTest;

/**
 * Bons de commande sur une vraie base : cycle de vie complet (brouillon → lignes → validation → PDF → annulation
 * → PDF refusé),
 * refus des opérations interdites, validation des entrées, bons de démonstration du seed (dont un en retard)
 * et suppressions refusées d'un produit ou d'un fournisseur lié à un bon.
 *
 * Chaque test est annulé à la fin (rollback) : les bons créés ne restent pas en base. Seuls les numéros
 * de la séquence des références sont consommés, ce qui est sans conséquence.
 */
class PurchaseOrderIntegrationTest extends IntegrationTest {

    private static final String REFERENCE_PATTERN = "BC-\\d{4}-\\d{4}";

    @Autowired
    private Clock clock;

    @Test
    void endpoints_withoutToken_return401() throws Exception {
        mockMvc.perform(get("/api/purchase-orders")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/purchase-orders/1")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/purchase-orders/proposals")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/purchase-orders/1/pdf")).andExpect(status().isUnauthorized());
    }

    /** Seed : ElectroComposants livraison prévue il y a 2 jours (en retard), Visserie Express demain. */
    @Test
    void findAll_onDemoData_flagsTheLateOrder() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);

        String body = mockMvc.perform(get("/api/purchase-orders").param("status", "VALIDATED")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].status").value(everyItem(is("VALIDATED"))))
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> electro = orderOf(body, "ElectroComposants");
        assertThat(electro.get("late")).isEqualTo(true);
        assertThat(electro.get("reference").toString()).matches(REFERENCE_PATTERN);
        assertThat(electro.get("expectedDeliveryDate")).isEqualTo(today().minusDays(2).toString());
        assertThat(electro.get("lineCount")).isEqualTo(1);
        // 10 ESP32 à 7,90 €
        assertThat(((Number) electro.get("totalAmount")).doubleValue()).isEqualTo(79.0);

        Map<String, Object> screws = orderOf(body, "Visserie Express");
        assertThat(screws.get("late")).isEqualTo(false);
        assertThat(screws.get("expectedDeliveryDate")).isEqualTo(today().plusDays(1).toString());
    }

    @Test
    void findAll_newestFirst_andFilterByStatus() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long draftId = createDraft(bearer, "Atelier Fournitures");

        mockMvc.perform(get("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(draftId))
                .andExpect(jsonPath("$.content[0].lineCount").value(0))
                .andExpect(jsonPath("$.content[0].totalAmount").value(0.0));

        mockMvc.perform(get("/api/purchase-orders").param("status", "DRAFT").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(contains((int) draftId)));

        mockMvc.perform(get("/api/purchase-orders").param("status", "UNKNOWN").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isBadRequest());
    }

    /**
     * Parcours complet du magasinier, du brouillon vide jusqu'à l'annulation du bon validé
     * (l'annulation est réservée au responsable depuis l'étape 8b).
     */
    @Test
    void fullLifecycle_createEditValidateExportCancel() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long mdfId = productIdBySku(bearer, "CON-MDF-3MM");
        long alcoholId = productIdBySku(bearer, "CON-IPA-1L");
        long plateId = productIdBySku(bearer, "CON-PEI-235");

        // 1. Brouillon vide
        String created = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierIdByName(bearer, "Atelier Fournitures"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reference", matchesPattern(REFERENCE_PATTERN)))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.supplierName").value("Atelier Fournitures"))
                .andExpect(jsonPath("$.supplierEmail").value("contact@atelier-fournitures.be"))
                // Bon sans ligne : aucun délai encore (il suivra le plus long des produits ajoutés)
                .andExpect(jsonPath("$.leadTimeDays").value(0))
                .andExpect(jsonPath("$.createdByName").value("Marc Magasinier"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.validatedAt").value(nullValue()))
                .andExpect(jsonPath("$.expectedDeliveryDate").value(nullValue()))
                .andExpect(jsonPath("$.late").value(false))
                .andExpect(jsonPath("$.lines", empty()))
                .andReturn().getResponse().getContentAsString();
        long orderId = ((Number) JsonPath.read(created, "$.id")).longValue();
        String reference = JsonPath.read(created, "$.reference");

        // 2. Lignes : prix actuel du produit, pas de justification, tri par nom de produit
        addLine(bearer, orderId, mdfId, 20)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines[0].id").isNumber())
                .andExpect(jsonPath("$.lines[0].sku").value("CON-MDF-3MM"))
                .andExpect(jsonPath("$.lines[0].unit").value("pièce"))
                .andExpect(jsonPath("$.lines[0].packSize").value(10))
                .andExpect(jsonPath("$.lines[0].quantityOrdered").value(20))
                .andExpect(jsonPath("$.lines[0].quantityReceived").value(0))
                .andExpect(jsonPath("$.lines[0].unitPrice").value(2.35))
                .andExpect(jsonPath("$.lines[0].vatRate").value(21))
                .andExpect(jsonPath("$.lines[0].lineTotal").value(47.0))
                .andExpect(jsonPath("$.lines[0].justification").value(nullValue()));
        addLine(bearer, orderId, plateId, 1).andExpect(status().isCreated());
        String withLines = addLine(bearer, orderId, alcoholId, 6)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines[*].sku").value(contains("CON-IPA-1L", "CON-MDF-3MM", "CON-PEI-235")))
                .andExpect(jsonPath("$.lineCount").value(3))
                // 6 × 9,80 + 20 × 2,35 + 1 × 29,00
                .andExpect(jsonPath("$.totalAmount").value(134.8))
                .andReturn().getResponse().getContentAsString();
        long mdfLineId = lineIdOf(withLines, "CON-MDF-3MM");
        long plateLineId = lineIdOf(withLines, "CON-PEI-235");

        // 3. Modification puis suppression d'une ligne
        mockMvc.perform(put("/api/purchase-orders/%d/lines/%d".formatted(orderId, mdfLineId))
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": 30}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[1].quantityOrdered").value(30))
                .andExpect(jsonPath("$.lines[1].lineTotal").value(70.5));
        mockMvc.perform(delete("/api/purchase-orders/%d/lines/%d".formatted(orderId, plateLineId))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[*].sku").value(contains("CON-IPA-1L", "CON-MDF-3MM")))
                .andExpect(jsonPath("$.totalAmount").value(129.3));

        // 4. Le PDF d'un brouillon est refusé
        mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + reference + " a le statut « brouillon » : "
                        + "seul un bon validé, partiellement reçu, reçu ou soldé peut être exporté en PDF"));

        // 5. Validation : livraison prévue = aujourd'hui + 6 jours de délai
        postAction(bearer, orderId, "validate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.validatedAt").isNotEmpty())
                .andExpect(jsonPath("$.expectedDeliveryDate").value(today().plusDays(6).toString()))
                .andExpect(jsonPath("$.leadTimeDays").value(6))
                .andExpect(jsonPath("$.late").value(false));

        // 6. Un bon validé n'est plus modifiable
        addLine(bearer, orderId, plateId, 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + reference
                        + " a le statut « validé » : seul un brouillon peut être modifié ou supprimé"));
        mockMvc.perform(delete("/api/purchase-orders/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict());
        postAction(bearer, orderId, "validate").andExpect(status().isConflict());

        // 7. PDF : document téléchargeable, nommé d'après la référence
        byte[] pdf = mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + reference + ".pdf\""))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 4)).isEqualTo("%PDF");
        String text = new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1);
        // Total HTVA 129,30 € ; TVA indicative à 21 % : 27,153 arrondi à 27,15 € ; total TVAC 156,45 €
        assertThat(text).contains("BON DE COMMANDE", reference, "Atelier Fournitures", "Alcool isopropylique",
                "Établi par Marc Magasinier", "Livraison prévue", "129,30", "TVA 21 %", "27,15", "Total TVAC",
                "156,45");
        // Émetteur : l'entreprise de la fiche (données de démo), Prévistock n'est cité que comme logiciel
        assertThat(text).contains("Imprim3D", "Rue de l'Atelier 12", "1000 Bruxelles",
                "TVA : BE 0123.456.789", "magasin@imprim3d.example", "Généré avec Prévistock · " + reference)
                .doesNotContain("Service magasin", "Atelier de fabrication");

        // 8. Annulation, une seule fois, par le responsable (le magasinier reçoit 403 avant même la lecture du bon)
        postAction(bearer, orderId, "cancel").andExpect(status().isForbidden());
        String responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        postAction(responsible, orderId, "cancel")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        postAction(responsible, orderId, "cancel")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", matchesPattern(".*a le statut « annulé ».*")));

        // 9. Un bon annulé ne doit plus être envoyé : son PDF est refusé
        mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + reference + " a le statut « annulé » : "
                        + "seul un bon validé, partiellement reçu, reçu ou soldé peut être exporté en PDF"));
    }

    @Test
    void addLine_refusesProductOfAnotherSupplierAndDuplicates() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long orderId = createDraft(bearer, "Atelier Fournitures");
        long mdfId = productIdBySku(bearer, "CON-MDF-3MM");

        addLine(bearer, orderId, productIdBySku(bearer, "VIS-M3-10"), 100)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le produit « Vis CHC M3 x 10 mm inox » n'est pas fourni par "
                        + "Atelier Fournitures : il ne peut pas figurer dans ce bon"));

        addLine(bearer, orderId, mdfId, 10).andExpect(status().isCreated());
        addLine(bearer, orderId, mdfId, 10)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le produit « Panneau MDF 3 mm pour découpe laser (60 x 40 cm) » "
                        + "figure déjà dans ce bon : modifiez la quantité de sa ligne"));
    }

    @Test
    void unknownResources_return404() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long orderId = createDraft(bearer, "Atelier Fournitures");

        mockMvc.perform(get("/api/purchase-orders/999999").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Bon de commande introuvable (id 999999)"));
        addLine(bearer, orderId, 999999, 1)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Produit introuvable (id 999999)"));
        mockMvc.perform(put("/api/purchase-orders/%d/lines/999999".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": 3}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": 999999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Fournisseur introuvable (id 999999)"));
    }

    @Test
    void invalidInput_returns400WithFieldErrors() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long orderId = createDraft(bearer, "Atelier Fournitures");

        mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.supplierId").value("Le fournisseur est obligatoire"));
        mockMvc.perform(post("/api/purchase-orders/%d/lines".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": 0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.productId").exists())
                .andExpect(jsonPath("$.fieldErrors.quantity").value("La quantité doit être d'au moins 1"));
        addLine(bearer, orderId, productIdBySku(bearer, "CON-MDF-3MM"), 1_000_001)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.quantity").value("La quantité ne peut pas dépasser 1 000 000"));
    }

    @Test
    void validate_emptyDraft_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long orderId = createDraft(bearer, "Atelier Fournitures");

        postAction(bearer, orderId, "validate")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", matchesPattern(".*ne contient aucune ligne : il ne peut pas être validé")));
    }

    @Test
    void cancel_draft_returns409_andDeleteDraft_returns204() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long orderId = createDraft(bearer, "Atelier Fournitures");
        addLine(bearer, orderId, productIdBySku(bearer, "CON-MDF-3MM"), 10).andExpect(status().isCreated());

        // Annuler est réservé au responsable : c'est lui qui reçoit le 409 (un magasinier reçoit 403)
        postAction(bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD), orderId, "cancel")
                .andExpect(status().isConflict());

        mockMvc.perform(delete("/api/purchase-orders/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/purchase-orders/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound());
    }

    // ---------- TVA par produit ----------

    /**
     * Le taux de TVA est copié dans la ligne à sa création, comme le prix : le changer ensuite sur le produit ne
     * modifie pas le bon. Le PDF imprime le taux de chaque ligne et une ligne de TVA par taux présent.
     */
    @Test
    void vatRate_isFrozenOnTheLine_andThePdfSummarizesEachRate() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Atelier Fournitures");
        String productJson = """
                {"sku": "TST-TVA-06", "name": "Manuel d'atelier", "unit": "pièce", "minThreshold": 1,
                 "packSize": 1, "unitPrice": 10.00, "vatRate": %d, "leadTimeDays": 6, "supplierId": %d}
                """;
        String product = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson.formatted(6, supplierId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long bookId = ((Number) JsonPath.read(product, "$.id")).longValue();

        long orderId = createDraft(bearer, "Atelier Fournitures");
        // 10 × 10,00 = 100,00 à 6 % ; 6 × 9,80 = 58,80 à 21 % (taux du jeu de démonstration)
        addLine(bearer, orderId, bookId, 10).andExpect(status().isCreated());
        addLine(bearer, orderId, productIdBySku(bearer, "CON-IPA-1L"), 6).andExpect(status().isCreated());

        // Le produit passe à 12 % APRÈS la création de sa ligne
        mockMvc.perform(put("/api/products/" + bookId).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson.formatted(12, supplierId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vatRate").value(12));

        // Le total à l'écran reste HTVA ; la ligne garde le taux de sa création
        String detail = postAction(bearer, orderId, "validate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(158.8))
                .andExpect(jsonPath("$.lines[?(@.sku == 'TST-TVA-06')].vatRate").value(contains(6)))
                .andExpect(jsonPath("$.lines[?(@.sku == 'CON-IPA-1L')].vatRate").value(contains(21)))
                .andReturn().getResponse().getContentAsString();
        String reference = JsonPath.read(detail, "$.reference");

        byte[] pdf = mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        String text = new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1);
        // TVA 21 % : 58,80 × 0,21 = 12,348 → 12,35 ; TVA 6 % : 6,00 ; TVAC = 158,80 + 18,35 = 177,15
        assertThat(text).contains(reference, "PU HTVA", "TVA", "6 %", "21 %", "Total HTVA", "158,80",
                "TVA 21 %", "12,35", "TVA 6 %", "6,00", "Total TVAC", "177,15");
        assertThat(text).doesNotContain("12 %");
        // Ordre du récapitulatif : taux décroissant
        assertThat(text.indexOf("TVA 21 %")).isLessThan(text.indexOf("TVA 6 %"));
    }

    /**
     * Deux produits d'Atelier Fournitures (délai habituel 6 jours) avec leurs propres délais, 3 et 8 jours :
     * le bon prend le plus long, avant comme après la validation. Changer ensuite le délai d'un produit ne
     * modifie ni la livraison prévue ni le délai affiché du bon validé (écran et PDF).
     */
    @Test
    void leadTime_isTheLongestOfTheLines_andStaysStableOnceValidated() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Atelier Fournitures");
        String productJson = """
                {"sku": "%s", "name": "Produit délai %d", "unit": "pièce", "minThreshold": 1,
                 "packSize": 1, "unitPrice": 1.00, "vatRate": 21, "leadTimeDays": %d, "supplierId": %d}
                """;
        long fastId = createProduct(bearer, productJson.formatted("TST-DEL-03", 3, 3, supplierId));
        long slowId = createProduct(bearer, productJson.formatted("TST-DEL-08", 8, 8, supplierId));

        long orderId = createDraft(bearer, "Atelier Fournitures");
        addLine(bearer, orderId, fastId, 1)
                .andExpect(jsonPath("$.leadTimeDays").value(3));
        addLine(bearer, orderId, slowId, 1)
                .andExpect(jsonPath("$.leadTimeDays").value(8));

        postAction(bearer, orderId, "validate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expectedDeliveryDate").value(today().plusDays(8).toString()))
                .andExpect(jsonPath("$.leadTimeDays").value(8));

        // Le produit le plus lent passe à 20 jours APRÈS la validation
        mockMvc.perform(put("/api/products/" + slowId).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson.formatted("TST-DEL-08", 8, 20, supplierId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leadTimeDays").value(20));

        mockMvc.perform(get("/api/purchase-orders/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expectedDeliveryDate").value(today().plusDays(8).toString()))
                .andExpect(jsonPath("$.leadTimeDays").value(8));
        byte[] pdf = mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1))
                .contains("Délai de livraison", "8 jours")
                .doesNotContain("Délai fournisseur", "20 jours");
    }

    // ---------- Conséquences sur les produits et les fournisseurs ----------

    @Test
    void deleteProduct_presentInAnOrder_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "Atelier Fournitures");
        // Produit neuf, sans mouvement : seule sa présence dans un bon empêche la suppression
        String product = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "TST-BC-01", "name": "Produit commandé", "unit": "pièce", "minThreshold": 1,
                                 "packSize": 1, "unitPrice": 1.00, "vatRate": 21, "leadTimeDays": 6, "supplierId": %d}
                                """.formatted(supplierId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long productId = ((Number) JsonPath.read(product, "$.id")).longValue();
        addLine(bearer, createDraft(bearer, "Atelier Fournitures"), productId, 1).andExpect(status().isCreated());

        mockMvc.perform(delete("/api/products/" + productId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Ce produit figure dans des bons de commande : il ne peut pas être supprimé"));
    }

    @Test
    void deleteSupplier_withAnOrder_returns409() throws Exception {
        // Gestion des fournisseurs réservée au responsable
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        // Fournisseur neuf, sans produit : seul son bon (vide) empêche la suppression
        String supplier = mockMvc.perform(post("/api/suppliers").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Fournisseur commandé\", \"leadTimeDays\": 3}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long supplierId = ((Number) JsonPath.read(supplier, "$.id")).longValue();
        createDraft(bearer, "Fournisseur commandé");

        mockMvc.perform(delete("/api/suppliers/" + supplierId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Ce fournisseur a des bons de commande : il ne peut pas être supprimé"));
    }

    /**
     * HORS transaction de test : la session Hibernate se ferme à la fin de chaque service, comme en production
     * (open-in-view désactivé). Fournisseur, auteur, lignes et produits doivent donc être chargés avec les bons,
     * sinon une LazyInitializationException apparaîtrait. Lecture seule des bons du seed : rien n'est écrit.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void listAndDetail_outsideTestTransaction_loadEverythingWithoutLazyError() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", not(empty())))
                .andExpect(jsonPath("$.content[0].supplierName").isNotEmpty());
        // Le bon validé du seed, retrouvé par la recherche (il n'est pas forcément sur la première page)
        String list = mockMvc.perform(get("/api/purchase-orders").param("status", "VALIDATED")
                        .param("search", "ElectroComposants").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long electroId = ((Number) orderOf(list, "ElectroComposants").get("id")).longValue();

        mockMvc.perform(get("/api/purchase-orders/" + electroId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdByName").value("Marc Magasinier"))
                .andExpect(jsonPath("$.lines", hasSize(1)))
                .andExpect(jsonPath("$.lines[0].sku").value("ELE-ESP32"))
                .andExpect(jsonPath("$.lines[0].quantityOrdered").value(10));
        mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(electroId)).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    /** Crée un produit à partir de sa fiche JSON et renvoie son identifiant. */
    private long createProduct(String bearer, String productJson) throws Exception {
        String body = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    /** Crée un brouillon vide pour un fournisseur (retrouvé par son nom) et renvoie son identifiant. */
    private long createDraft(String bearer, String supplierName) throws Exception {
        String body = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierIdByName(bearer, supplierName))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private ResultActions addLine(String bearer, long orderId, long productId, int quantity) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/lines".formatted(orderId))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\": %d, \"quantity\": %d}".formatted(productId, quantity)));
    }

    private ResultActions postAction(String bearer, long orderId, String action) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/%s".formatted(orderId, action))
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private static long lineIdOf(String detail, String sku) {
        List<Map<String, Object>> lines = JsonPath.read(detail, "$.lines");
        return lines.stream()
                .filter(line -> sku.equals(line.get("sku")))
                .map(line -> ((Number) line.get("id")).longValue())
                .findFirst()
                .orElseThrow(() -> new AssertionError("Ligne « " + sku + " » absente du bon"));
    }

    /** Premier bon de la liste adressé à ce fournisseur. */
    private static Map<String, Object> orderOf(String list, String supplierName) {
        List<Map<String, Object>> orders = JsonPath.read(list, "$.content");
        return orders.stream()
                .filter(order -> supplierName.equals(order.get("supplierName")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Aucun bon pour « " + supplierName + " »"));
    }
}
