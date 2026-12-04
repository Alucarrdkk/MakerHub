package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import be.makerhub.IntegrationTest;
import be.makerhub.order.dto.ReceptionLineRequest;

/**
 * Réception des livraisons et solde des bons, sur une vraie base : stock mis à jour par des mouvements d'entrée
 * (motif, auteur, stock après), statuts, atomicité d'une réception refusée, conséquences du solde sur les
 * propositions et le retard, validation des entrées.
 *
 * Les bons sont créés par les tests sur des produits du seed d'Atelier Fournitures ; le stock attendu est
 * calculé à partir du stock relu avant la réception, pour ne pas dépendre des valeurs de démonstration.
 * Chaque test est annulé à la fin (rollback).
 */
class ReceptionIntegrationTest extends IntegrationTest {

    private static final String MDF = "CON-MDF-3MM";
    private static final String ALCOHOL = "CON-IPA-1L";

    @Autowired
    private ReceptionService receptionService;

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void endpoints_withoutToken_return401() throws Exception {
        mockMvc.perform(post("/api/purchase-orders/1/receptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lines\": [{\"lineId\": 1, \"quantity\": 1}]}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/purchase-orders/1/close")).andExpect(status().isUnauthorized());
    }

    /** Commande de 20 MDF et 6 flacons : livraison partielle par le magasinier, puis le reste par la responsable. */
    @Test
    void partialThenFinalReception_updatesStockLinesStatusAndHistory() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long mdfId = productIdBySku(bearer, MDF);
        long alcoholId = productIdBySku(bearer, ALCOHOL);
        int mdfStock = currentStock(bearer, mdfId);
        int alcoholStock = currentStock(bearer, alcoholId);
        String order = createValidatedOrder(bearer);
        long orderId = idOf(order);
        String reference = JsonPath.read(order, "$.reference");
        long mdfLineId = lineIdOf(order, MDF);
        long alcoholLineId = lineIdOf(order, ALCOHOL);

        // 1. Réception partielle : 5 MDF sur 20, rien pour l'alcool
        receive(bearer, orderId, receptionJson(mdfLineId, 5))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.late").value(false))
                .andExpect(jsonPath("$.lines[?(@.sku == '" + MDF + "')].quantityReceived").value(hasItem(5)))
                .andExpect(jsonPath("$.lines[?(@.sku == '" + MDF + "')].remainingQuantity").value(hasItem(15)))
                .andExpect(jsonPath("$.lines[?(@.sku == '" + ALCOHOL + "')].quantityReceived").value(hasItem(0)))
                .andExpect(jsonPath("$.lines[?(@.sku == '" + ALCOHOL + "')].remainingQuantity").value(hasItem(6)));
        assertProductStock(bearer, mdfId, mdfStock + 5);
        assertProductStock(bearer, alcoholId, alcoholStock);
        // Trace dans l'historique : entrée, motif avec la référence, auteur connecté, stock réel après
        movementsOf(bearer, mdfId)
                .andExpect(jsonPath("$.content[0].type").value("IN"))
                .andExpect(jsonPath("$.content[0].quantity").value(5))
                .andExpect(jsonPath("$.content[0].stockAfter").value(mdfStock + 5))
                .andExpect(jsonPath("$.content[0].reason").value("Réception du bon " + reference))
                .andExpect(jsonPath("$.content[0].createdByName").value("Marc Magasinier"));
        mockMvc.perform(get("/api/purchase-orders").param("status", "PARTIALLY_RECEIVED")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(hasItem((int) orderId)));

        // 2. Seconde réception, par un autre utilisateur : le reste des deux lignes → RECEIVED
        String responsable = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        receive(responsable, orderId, """
                {"lines": [{"lineId": %d, "quantity": 15}, {"lineId": %d, "quantity": 6}]}
                """.formatted(mdfLineId, alcoholLineId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECEIVED"))
                .andExpect(jsonPath("$.late").value(false))
                .andExpect(jsonPath("$.lines[?(@.sku == '" + MDF + "')].quantityReceived").value(hasItem(20)))
                .andExpect(jsonPath("$.lines[?(@.sku == '" + ALCOHOL + "')].quantityReceived").value(hasItem(6)))
                .andExpect(jsonPath("$.lines[*].remainingQuantity").value(everyItem(is(0))));
        assertProductStock(bearer, mdfId, mdfStock + 20);
        assertProductStock(bearer, alcoholId, alcoholStock + 6);
        movementsOf(bearer, alcoholId)
                .andExpect(jsonPath("$.content[0].quantity").value(6))
                .andExpect(jsonPath("$.content[0].stockAfter").value(alcoholStock + 6))
                .andExpect(jsonPath("$.content[0].createdByName").value("Rita Responsable"));

        // 3. Bon entièrement reçu : plus de réception ni de solde, mais le PDF reste disponible
        receive(bearer, orderId, receptionJson(mdfLineId, 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + reference
                        + " a le statut « reçu » : seul un bon validé ou partiellement reçu peut être réceptionné"));
        close(bearer, orderId).andExpect(status().isConflict());
        downloadPdf(bearer, orderId).andExpect(status().isOk());
    }

    /**
     * La 2e ligne dépasse son reste : la 1re, pourtant correcte, n'est pas appliquée non plus.
     * Ce test prouve que TOUTES les lignes sont contrôlées avant la première écriture (aucun stock modifié,
     * aucun mouvement créé, aucune quantité reçue). Il ne prouve pas l'annulation (rollback) d'écritures
     * déjà faites : il n'y en a aucune, et la transaction du test n'est de toute façon jamais validée.
     */
    @Test
    void receptionWithOneLineAboveRemaining_appliesNothing() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long mdfId = productIdBySku(bearer, MDF);
        long alcoholId = productIdBySku(bearer, ALCOHOL);
        int mdfStock = currentStock(bearer, mdfId);
        int alcoholStock = currentStock(bearer, alcoholId);
        long mdfMovements = movementCount(bearer, mdfId);
        String order = createValidatedOrder(bearer);
        long orderId = idOf(order);

        receive(bearer, orderId, """
                {"lines": [{"lineId": %d, "quantity": 5}, {"lineId": %d, "quantity": 7}]}
                """.formatted(lineIdOf(order, MDF), lineIdOf(order, ALCOHOL)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Produit « Alcool isopropylique 99 % (1 L) » : "
                        + "impossible de réceptionner 7, il reste 6 à recevoir"));

        assertProductStock(bearer, mdfId, mdfStock);
        assertProductStock(bearer, alcoholId, alcoholStock);
        assertThat(movementCount(bearer, mdfId)).isEqualTo(mdfMovements);
        mockMvc.perform(get("/api/purchase-orders/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.lines[*].quantityReceived").value(everyItem(is(0))));
    }

    /**
     * Bon du seed en retard (10 ESP32, livraison prévue il y a 2 jours) : 4 arrivent, le reste ne viendra pas.
     * Une fois soldé, le bon n'est plus en retard et ses 6 ESP32 manquants ne comptent plus dans les propositions.
     */
    @Test
    void closePartiallyReceivedOrder_removesRemainderFromProposalsAndLateFlag() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String esp32Order = mockMvc.perform(get("/api/purchase-orders/" + seedOrderId(bearer, "ElectroComposants"))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andReturn().getResponse().getContentAsString();
        long orderId = idOf(esp32Order);
        int esp32Stock = currentStock(bearer, productIdBySku(bearer, "ELE-ESP32"));

        // Encore attendu après une réception partielle : toujours en retard
        receive(bearer, orderId, receptionJson(lineIdOf(esp32Order, "ELE-ESP32"), 4))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.late").value(true));

        close(bearer, orderId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.late").value(false))
                .andExpect(jsonPath("$.lines[0].quantityReceived").value(4));
        mockMvc.perform(get("/api/purchase-orders").param("status", "CLOSED").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(orderId))
                .andExpect(jsonPath("$.content[0].status").value("CLOSED"))
                .andExpect(jsonPath("$.content[0].late").value(false));

        // Le reliquat (6) n'est plus « déjà en commande »
        String proposals = mockMvc.perform(post("/api/purchase-orders/proposals").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String justification = proposedLineOf(bearer, proposals, "ELE-ESP32");
        assertThat(justification).contains("− stock " + (esp32Stock + 4) + " ;", "− déjà en commande 0 ;");

        // Un bon soldé reste exportable, mais ne se solde ni ne se réceptionne plus
        downloadPdf(bearer, orderId).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
        close(bearer, orderId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", endsWith(
                        "a le statut « soldé » : seul un bon partiellement reçu peut être soldé "
                                + "(un bon validé dont rien n'est arrivé s'annule)")));
        receive(bearer, orderId, receptionJson(lineIdOf(esp32Order, "ELE-ESP32"), 1)).andExpect(status().isConflict());
    }

    @Test
    void partiallyReceivedOrder_stillCountsItsRemainderAsOnOrder() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String esp32Order = mockMvc.perform(get("/api/purchase-orders/" + seedOrderId(bearer, "ElectroComposants"))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andReturn().getResponse().getContentAsString();
        receive(bearer, idOf(esp32Order), receptionJson(lineIdOf(esp32Order, "ELE-ESP32"), 4))
                .andExpect(status().isOk());

        String proposals = mockMvc.perform(post("/api/purchase-orders/proposals").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(proposedLineOf(bearer, proposals, "ELE-ESP32")).contains("− déjà en commande 6 ;");
    }

    @Test
    void close_validatedOrder_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String order = createValidatedOrder(bearer);

        close(bearer, idOf(order))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + JsonPath.read(order, "$.reference")
                        + " a le statut « validé » : seul un bon partiellement reçu peut être soldé "
                        + "(un bon validé dont rien n'est arrivé s'annule)"));
    }

    @Test
    void receive_draftOrCancelledOrder_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String order = createValidatedOrder(bearer);
        long orderId = idOf(order);
        // Annulation réservée au responsable
        mockMvc.perform(post("/api/purchase-orders/%d/cancel".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD)))
                .andExpect(status().isOk());

        receive(bearer, orderId, receptionJson(lineIdOf(order, MDF), 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + JsonPath.read(order, "$.reference")
                        + " a le statut « annulé » : seul un bon validé ou partiellement reçu peut être réceptionné"));

        String draft = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierIdByName(bearer, "Atelier Fournitures"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        receive(bearer, idOf(draft), receptionJson(1, 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("« brouillon »")));
    }

    @Test
    void receive_unknownOrderOrLineOfAnotherOrder_returns404() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String order = createValidatedOrder(bearer);
        String seedOrder = mockMvc.perform(get("/api/purchase-orders/" + seedOrderId(bearer, "ElectroComposants"))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andReturn().getResponse().getContentAsString();
        long lineOfAnotherOrder = lineIdOf(seedOrder, "ELE-ESP32");

        receive(bearer, idOf(order), receptionJson(lineOfAnotherOrder, 1))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Ligne introuvable (id " + lineOfAnotherOrder
                        + ") dans le bon " + JsonPath.read(order, "$.reference")));
        receive(bearer, 999999, receptionJson(1, 1))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Bon de commande introuvable (id 999999)"));
        close(bearer, 999999).andExpect(status().isNotFound());
    }

    @Test
    void receive_sameLineTwice_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String order = createValidatedOrder(bearer);
        long mdfLineId = lineIdOf(order, MDF);

        receive(bearer, idOf(order), """
                {"lines": [{"lineId": %d, "quantity": 2}, {"lineId": %d, "quantity": 3}]}
                """.formatted(mdfLineId, mdfLineId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("La ligne (id " + mdfLineId
                        + ") figure plusieurs fois dans la réception : indiquez sa quantité une seule fois"));
    }

    @Test
    void receive_invalidInput_returns400WithFieldErrors() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long orderId = idOf(createValidatedOrder(bearer));

        receive(bearer, orderId, "{\"lines\": []}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.lines").value("Indiquez au moins une ligne reçue"));
        receive(bearer, orderId, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.lines").value("Indiquez au moins une ligne reçue"));
        receive(bearer, orderId, "{\"lines\": [{\"quantity\": 0}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors['lines[0].lineId']").value("La ligne est obligatoire"))
                .andExpect(jsonPath("$.fieldErrors['lines[0].quantity']").value("La quantité doit être d'au moins 1"));
        receive(bearer, orderId, "{\"lines\": [{\"lineId\": 1, \"quantity\": 1000001}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors['lines[0].quantity']").value("La quantité ne peut pas dépasser 1 000 000"));
        receive(bearer, orderId, "{\"lines\": [null]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors['lines[0]']").value("La ligne reçue est obligatoire"));
    }

    /**
     * Appel direct du service dans la transaction du test : le bon chargé avant la réception doit rester géré
     * par Hibernate après les mouvements de stock (aucun vidage de session), et ses changements enregistrés.
     */
    @Test
    void receive_keepsTheOrderManagedAfterStockMovements() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String created = createValidatedOrder(bearer);
        long orderId = idOf(created);
        PurchaseOrder order = purchaseOrderService.getOrder(orderId);

        receptionService.receive(orderId, List.of(new ReceptionLineRequest(lineIdOf(created, MDF), 20),
                new ReceptionLineRequest(lineIdOf(created, ALCOHOL), 2)), MAGASINIER);

        assertThat(entityManager.contains(order)).isTrue();
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.PARTIALLY_RECEIVED);
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM purchase_orders WHERE id = ?", String.class, orderId))
                .isEqualTo("PARTIALLY_RECEIVED");
        assertThat(jdbcTemplate.queryForList(
                "SELECT quantity_received FROM purchase_order_lines WHERE purchase_order_id = ?", Integer.class, orderId))
                .containsExactlyInAnyOrder(20, 2);
    }

    // ---------- Outils ----------

    /** Bon validé pour Atelier Fournitures : 20 panneaux MDF et 6 flacons d'alcool. Renvoie son détail JSON. */
    private String createValidatedOrder(String bearer) throws Exception {
        String draft = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierIdByName(bearer, "Atelier Fournitures"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = idOf(draft);
        addLine(bearer, orderId, productIdBySku(bearer, MDF), 20);
        addLine(bearer, orderId, productIdBySku(bearer, ALCOHOL), 6);
        return mockMvc.perform(post("/api/purchase-orders/%d/validate".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void addLine(String bearer, long orderId, long productId, int quantity) throws Exception {
        mockMvc.perform(post("/api/purchase-orders/%d/lines".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\": %d, \"quantity\": %d}".formatted(productId, quantity)))
                .andExpect(status().isCreated());
    }

    private ResultActions receive(String bearer, long orderId, String json) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/receptions".formatted(orderId))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private ResultActions close(String bearer, long orderId) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/close".formatted(orderId))
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private ResultActions downloadPdf(String bearer, long orderId) throws Exception {
        return mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(orderId))
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private static String receptionJson(long lineId, int quantity) {
        return "{\"lines\": [{\"lineId\": %d, \"quantity\": %d}]}".formatted(lineId, quantity);
    }

    private ResultActions movementsOf(String bearer, long productId) throws Exception {
        return mockMvc.perform(get("/api/stock-movements").param("productId", String.valueOf(productId))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
    }

    private long movementCount(String bearer, long productId) throws Exception {
        String body = movementsOf(bearer, productId).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.totalElements")).longValue();
    }

    private int currentStock(String bearer, long productId) throws Exception {
        String body = mockMvc.perform(get("/api/products/" + productId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.currentStock");
    }

    private void assertProductStock(String bearer, long productId, int expectedStock) throws Exception {
        assertThat(currentStock(bearer, productId)).isEqualTo(expectedStock);
    }

    /** Identifiant du bon validé du seed adressé à ce fournisseur. */
    private long seedOrderId(String bearer, String supplierName) throws Exception {
        String list = mockMvc.perform(get("/api/purchase-orders").param("status", "VALIDATED")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> orders = JsonPath.read(list, "$.content");
        return orders.stream()
                .filter(order -> supplierName.equals(order.get("supplierName")))
                .map(order -> ((Number) order.get("id")).longValue())
                .findFirst()
                .orElseThrow(() -> new AssertionError("Aucun bon validé pour « " + supplierName + " »"));
    }

    /** Justification de la ligne proposée pour ce produit, lue dans le détail des bons générés. */
    private String proposedLineOf(String bearer, String proposals, String sku) throws Exception {
        List<Map<String, Object>> orders = JsonPath.read(proposals, "$.orders");
        for (Map<String, Object> order : orders) {
            String detail = mockMvc.perform(get("/api/purchase-orders/" + order.get("id"))
                            .header(HttpHeaders.AUTHORIZATION, bearer))
                    .andReturn().getResponse().getContentAsString();
            List<Map<String, Object>> lines = JsonPath.read(detail, "$.lines");
            for (Map<String, Object> line : lines) {
                if (sku.equals(line.get("sku"))) {
                    return (String) line.get("justification");
                }
            }
        }
        throw new AssertionError("Aucune ligne proposée pour « " + sku + " »");
    }

    private static long idOf(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private static long lineIdOf(String detail, String sku) {
        List<Map<String, Object>> lines = JsonPath.read(detail, "$.lines");
        return lines.stream()
                .filter(line -> sku.equals(line.get("sku")))
                .map(line -> ((Number) line.get("id")).longValue())
                .findFirst()
                .orElseThrow(() -> new AssertionError("Ligne « " + sku + " » absente du bon"));
    }
}
