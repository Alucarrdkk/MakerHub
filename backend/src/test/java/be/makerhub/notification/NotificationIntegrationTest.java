package be.makerhub.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

import be.makerhub.IntegrationTest;

/**
 * Notifications sur une vraie base : seuil franchi lors d'une sortie de stock, vérification des ruptures prévues
 * et des retards sur les données de démonstration, anti-doublon, lecture, pagination, sécurité, suppression
 * d'un produit qui a des notifications, visibilité selon le rôle (notifications ciblées du circuit d'approbation).
 *
 * La vérification au démarrage est désactivée dans les tests (src/test/resources/application.properties) :
 * au début de chaque test, la table ne contient que la notification de démo du seed (demande d'approbation
 * APPROVAL_REQUESTED, visible par le responsable seulement) ; chaque test est annulé à la fin (rollback).
 */
class NotificationIntegrationTest extends IntegrationTest {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void endpoints_withoutToken_return401() throws Exception {
        mockMvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/notifications/unread-count")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/notifications/1/read")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/notifications/read-all")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/notifications/check")).andExpect(status().isUnauthorized());
    }

    @Test
    void exitCrossingThreshold_createsOneNotification_thenNoneWhileAlreadyBelow() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        // Seuil minimum 5
        long productId = createProduct(bearer, "TST-NOT-01");
        recordMovement(bearer, productId, "IN", 12);
        long unreadBefore = unreadCount(bearer);

        // 12 → 5 : le seuil est atteint
        recordMovement(bearer, productId, "OUT", 7);

        assertThat(unreadCount(bearer)).isEqualTo(unreadBefore + 1);
        List<Map<String, Object>> notifications = notificationsOfProduct(bearer, productId);
        assertThat(notifications).hasSize(1);
        Map<String, Object> notification = notifications.getFirst();
        assertThat(notification.get("type")).isEqualTo("THRESHOLD_REACHED");
        assertThat(notification.get("message"))
                .isEqualTo("Seuil minimum atteint pour « Produit TST-NOT-01 » : stock 5 pièce (seuil 5).");
        assertThat(notification.get("purchaseOrderId")).isNull();
        assertThat(notification.get("read")).isEqualTo(false);
        assertThat((String) notification.get("createdAt")).endsWith("Z");

        // 5 → 4 : déjà au seuil avant la sortie, pas de nouvelle alerte
        recordMovement(bearer, productId, "OUT", 1);
        // 4 → 10 → 3 : seuil de nouveau franchi, mais l'alerte précédente n'est pas lue (pas de doublon)
        recordMovement(bearer, productId, "IN", 6);
        recordMovement(bearer, productId, "OUT", 7);

        assertThat(notificationsOfProduct(bearer, productId)).hasSize(1);
        assertThat(unreadCount(bearer)).isEqualTo(unreadBefore + 1);
    }

    @Test
    void thresholdCrossedAgainAfterReading_createsNewNotification() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long productId = createProduct(bearer, "TST-NOT-02");
        recordMovement(bearer, productId, "IN", 12);
        recordMovement(bearer, productId, "OUT", 7);
        long firstId = ((Number) notificationsOfProduct(bearer, productId).getFirst().get("id")).longValue();
        markAsRead(bearer, firstId);

        // Remonte au-dessus du seuil, puis repasse en dessous
        recordMovement(bearer, productId, "IN", 10);
        recordMovement(bearer, productId, "OUT", 12);

        assertThat(notificationsOfProduct(bearer, productId)).hasSize(2);
    }

    @Test
    void check_onSeedData_notifiesStockoutsAndLateDelivery_thenCreatesNothingTheSecondTime() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long tpuId = productIdBySku(bearer, "FIL-TPU-RED");
        long esp32Id = productIdBySku(bearer, "ELE-ESP32");

        int created = check(bearer);

        // Seed : TPU rouge en rupture, ESP32 critique, bon ElectroComposants en retard
        assertThat(created).isGreaterThanOrEqualTo(3);
        List<Map<String, Object>> all = allNotifications(bearer);
        // Le responsable voit aussi la demande d'approbation du seed (bon à approuver), qui ne vient pas de la
        // vérification : on compte à part les types que la vérification crée
        List<Map<String, Object>> fromCheck = all.stream()
                .filter(notification -> List.of("STOCKOUT_FORECAST", "LATE_DELIVERY").contains(notification.get("type")))
                .toList();
        assertThat(fromCheck).hasSize(created);
        long approvalRequests = all.stream()
                .filter(notification -> "APPROVAL_REQUESTED".equals(notification.get("type")))
                .count();
        assertThat(all).hasSize(created + (int) approvalRequests);
        assertThat(messageFor(all, "STOCKOUT_FORECAST", "productId", tpuId))
                .isEqualTo("« Filament TPU flexible rouge 1,75 mm (500 g) » est en rupture de stock "
                        + "(délai de livraison : 4 jours).");
        assertThat(messageFor(all, "STOCKOUT_FORECAST", "productId", esp32Id))
                .startsWith("Rupture prévue le ")
                .endsWith("pour « Carte de développement ESP32 », avant la livraison la plus rapide possible "
                        + "(délai de livraison : 10 jours).");
        Map<String, Object> late = all.stream()
                .filter(notification -> "LATE_DELIVERY".equals(notification.get("type")))
                .findFirst().orElseThrow();
        assertThat(late.get("productId")).isNull();
        assertThat(late.get("purchaseOrderId")).isNotNull();
        assertThat((String) late.get("message")).matches(
                "Livraison en retard : le bon BC-\\d{4}-\\d{4} de ElectroComposants était attendu le \\d{2}/\\d{2}/\\d{4}\\.");

        // Rien de nouveau tant que les notifications ne sont pas lues
        assertThat(check(bearer)).isZero();
        // Une fois lues, la vérification suivante les rappelle (la situation dure). « Tout marquer comme lu »
        // porte sur tout ce que voit le responsable, demande d'approbation du seed comprise
        mockMvc.perform(post("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(created + (int) approvalRequests));
        assertThat(check(bearer)).isEqualTo(created);
    }

    @Test
    void markAsRead_isIdempotent_andUnknownIdReturns404() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        check(bearer);
        long id = ((Number) allNotifications(bearer).getFirst().get("id")).longValue();
        long unreadBefore = unreadCount(bearer);

        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(post("/api/notifications/{id}/read", id).header(HttpHeaders.AUTHORIZATION, bearer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id))
                    .andExpect(jsonPath("$.read").value(true));
        }
        assertThat(unreadCount(bearer)).isEqualTo(unreadBefore - 1);

        mockMvc.perform(post("/api/notifications/{id}/read", 999_999).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Notification introuvable (id 999999)"));
    }

    @Test
    void readAll_marksEverythingRead_andSecondCallCountsZero() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        int created = check(bearer);

        mockMvc.perform(post("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(created));

        assertThat(unreadCount(bearer)).isZero();
        mockMvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.content[*].read", everyItem(is(true))));
        mockMvc.perform(post("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void search_paginatesNewestFirst_andFiltersUnread() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        int created = check(bearer);
        List<Map<String, Object>> all = allNotifications(bearer);
        // Plus récentes d'abord : les id (attribués dans l'ordre de création) sont décroissants
        List<Long> ids = all.stream().map(notification -> ((Number) notification.get("id")).longValue()).toList();
        assertThat(ids).isSortedAccordingTo((a, b) -> Long.compare(b, a));

        mockMvc.perform(get("/api/notifications").param("page", "1").param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(created))
                .andExpect(jsonPath("$.totalPages").value((created + 1) / 2))
                .andExpect(jsonPath("$.content[0].id").value(ids.get(2)));

        markAsRead(bearer, ids.getFirst());
        mockMvc.perform(get("/api/notifications").param("unreadOnly", "true").param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.totalElements").value(created - 1))
                .andExpect(jsonPath("$.content[*].read", everyItem(is(false))));
        mockMvc.perform(get("/api/notifications").param("unreadOnly", "false").param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.totalElements").value(created));
    }

    /** ON DELETE CASCADE : une notification ne bloque pas la suppression de son produit (pas d'erreur 500). */
    @Test
    void deleteProductWithNotification_succeedsAndRemovesNotification() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        // Produit neuf, sans mouvement : stock 0, donc en rupture → notification à la vérification
        long productId = createProduct(bearer, "TST-NOT-03");
        check(bearer);
        assertThat(notificationsOfProduct(bearer, productId)).hasSize(1);

        mockMvc.perform(delete("/api/products/{id}", productId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNoContent());
        // Le test partage une seule transaction : on envoie le DELETE en base maintenant (en production,
        // il part à la fin de la requête), pour que PostgreSQL applique la cascade avant la relecture
        entityManager.flush();

        assertThat(notificationsOfProduct(bearer, productId)).isEmpty();
    }

    /** Un brouillon n'est jamais en retard : la vérification ne l'empêche pas d'être supprimé. */
    @Test
    void deleteDraftOrder_afterCheck_stillSucceeds() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long supplierId = supplierIdByName(bearer, "ElectroComposants");
        String body = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": " + supplierId + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = ((Number) JsonPath.read(body, "$.id")).longValue();
        check(bearer);

        mockMvc.perform(delete("/api/purchase-orders/{id}", orderId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNoContent());
    }

    // ---------- Visibilité selon le rôle ----------

    /** Seed : la demande d'approbation du bon à approuver est destinée aux seuls responsables. */
    @Test
    void approvalRequest_isListedAndCountedOnlyForResponsibles() throws Exception {
        String storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);

        assertThat(allNotifications(responsible)).extracting(notification -> notification.get("type"))
                .contains("APPROVAL_REQUESTED");
        assertThat(allNotifications(storekeeper)).extracting(notification -> notification.get("type"))
                .doesNotContain("APPROVAL_REQUESTED");
        long requests = unreadOfType(responsible, "APPROVAL_REQUESTED");
        assertThat(requests).isPositive();
        assertThat(unreadCount(responsible)).isEqualTo(unreadCount(storekeeper) + requests);
    }

    /** Une notification destinée au magasinier n'apparaît pas chez le responsable. */
    @Test
    void decisionForStorekeepers_isListedAndCountedOnlyForThem() throws Exception {
        String storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long storekeeperBefore = unreadCount(storekeeper);
        long responsibleBefore = unreadCount(responsible);

        long id = insertTargetedNotification("ORDER_APPROVED", "MAGASINIER");

        assertThat(unreadCount(storekeeper)).isEqualTo(storekeeperBefore + 1);
        assertThat(unreadCount(responsible)).isEqualTo(responsibleBefore);
        assertThat(idsOf(allNotifications(storekeeper))).contains(id);
        assertThat(idsOf(allNotifications(responsible))).doesNotContain(id);
    }

    /** Marquer la notification de l'autre rôle : 404, comme si elle n'existait pas ; elle reste non lue. */
    @Test
    void markAsRead_notificationOfTheOtherRole_returns404AndLeavesItUnread() throws Exception {
        String storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long requestId = idOfType(responsible, "APPROVAL_REQUESTED");
        long decisionId = insertTargetedNotification("ORDER_REJECTED", "MAGASINIER");

        mockMvc.perform(post("/api/notifications/{id}/read", requestId).header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Notification introuvable (id " + requestId + ")"));
        mockMvc.perform(post("/api/notifications/{id}/read", decisionId).header(HttpHeaders.AUTHORIZATION, responsible))
                .andExpect(status().isNotFound());

        assertThat(isRead(requestId)).isFalse();
        assertThat(isRead(decisionId)).isFalse();
        // Le bon destinataire, lui, peut la marquer
        mockMvc.perform(post("/api/notifications/{id}/read", requestId).header(HttpHeaders.AUTHORIZATION, responsible))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.read").value(true));
    }

    /** « Tout marquer comme lu » du magasinier n'efface pas la demande destinée au responsable, et inversement. */
    @Test
    void readAll_onlyMarksTheNotificationsVisibleByTheRole() throws Exception {
        String storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long requestId = idOfType(responsible, "APPROVAL_REQUESTED");
        long decisionId = insertTargetedNotification("ORDER_APPROVED", "MAGASINIER");

        mockMvc.perform(post("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk());

        assertThat(unreadCount(storekeeper)).isZero();
        assertThat(isRead(decisionId)).isTrue();
        assertThat(isRead(requestId)).isFalse();
        assertThat(unreadCount(responsible)).isPositive();

        long otherDecisionId = insertTargetedNotification("ORDER_REJECTED", "MAGASINIER");
        mockMvc.perform(post("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, responsible))
                .andExpect(status().isOk());

        assertThat(isRead(requestId)).isTrue();
        assertThat(isRead(otherDecisionId)).isFalse();
        assertThat(unreadCount(storekeeper)).isEqualTo(1);
    }

    /** Les alertes existantes (sans destinataire) restent communes : mêmes notifications pour les deux rôles. */
    @Test
    void commonNotifications_areVisibleByBothRoles() throws Exception {
        String storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        assertThat(check(storekeeper)).isPositive();

        List<Long> commonForStorekeeper = idsOf(commonOnly(allNotifications(storekeeper)));
        List<Long> commonForResponsible = idsOf(commonOnly(allNotifications(responsible)));

        assertThat(commonForStorekeeper).isNotEmpty().isEqualTo(commonForResponsible);
    }

    /** Notification ciblée insérée en SQL sur un bon validé du seed ; renvoie son id. */
    private long insertTargetedNotification(String type, String targetRole) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO notifications (type, message, purchase_order_id, target_role)
                VALUES (?, 'Notification ciblée de test',
                        (SELECT id FROM purchase_orders WHERE status = 'VALIDATED' ORDER BY id LIMIT 1), ?)
                RETURNING id
                """, Long.class, type, targetRole);
    }

    /** Relu en SQL : « tout marquer comme lu » est une mise à jour en masse. */
    private boolean isRead(long id) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT is_read FROM notifications WHERE id = ?", Boolean.class, id);
    }

    private long unreadOfType(String bearer, String type) throws Exception {
        return allNotifications(bearer).stream()
                .filter(notification -> type.equals(notification.get("type"))
                        && Boolean.FALSE.equals(notification.get("read")))
                .count();
    }

    /** Première notification de ce type visible par le rôle connecté. */
    private long idOfType(String bearer, String type) throws Exception {
        List<Map<String, Object>> ofType = allNotifications(bearer).stream()
                .filter(notification -> type.equals(notification.get("type")))
                .toList();
        assertThat(ofType).as("notifications " + type).isNotEmpty();
        return idsOf(ofType).getFirst();
    }

    private static List<Map<String, Object>> commonOnly(List<Map<String, Object>> notifications) {
        return notifications.stream()
                .filter(notification -> List.of("THRESHOLD_REACHED", "STOCKOUT_FORECAST", "LATE_DELIVERY")
                        .contains(notification.get("type")))
                .toList();
    }

    private static List<Long> idsOf(List<Map<String, Object>> notifications) {
        return notifications.stream().map(notification -> ((Number) notification.get("id")).longValue()).toList();
    }

    private int check(String bearer) throws Exception {
        String body = mockMvc.perform(post("/api/notifications/check").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created", greaterThanOrEqualTo(0)))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.created");
    }

    private long unreadCount(String bearer) throws Exception {
        String body = mockMvc.perform(get("/api/notifications/unread-count").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.count")).longValue();
    }

    private void markAsRead(String bearer, long id) throws Exception {
        mockMvc.perform(post("/api/notifications/{id}/read", id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
    }

    /** Toutes les notifications (une seule page de 100 suffit dans les tests), les plus récentes d'abord. */
    private List<Map<String, Object>> allNotifications(String bearer) throws Exception {
        String body = mockMvc.perform(get("/api/notifications").param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.content");
    }

    private List<Map<String, Object>> notificationsOfProduct(String bearer, long productId) throws Exception {
        return allNotifications(bearer).stream()
                .filter(notification -> notification.get("productId") != null
                        && ((Number) notification.get("productId")).longValue() == productId)
                .toList();
    }

    private static String messageFor(List<Map<String, Object>> notifications, String type, String idField, long id) {
        return notifications.stream()
                .filter(notification -> type.equals(notification.get("type"))
                        && notification.get(idField) != null
                        && ((Number) notification.get(idField)).longValue() == id)
                .map(notification -> (String) notification.get("message"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Aucune notification " + type + " pour " + idField + " " + id));
    }

    /** Produit de test chez Visserie Express : seuil minimum 5, stock initial 0. */
    private long createProduct(String bearer, String sku) throws Exception {
        long supplierId = supplierIdByName(bearer, "Visserie Express");
        String body = mockMvc.perform(post("/api/products").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "%s", "name": "Produit %s", "unit": "pièce", "minThreshold": 5,
                                 "packSize": 1, "unitPrice": 1.00, "vatRate": 21, "leadTimeDays": 2, "supplierId": %d}
                                """.formatted(sku, sku, supplierId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private void recordMovement(String bearer, long productId, String type, int quantity) throws Exception {
        mockMvc.perform(post("/api/stock-movements").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId": %d, "type": "%s", "quantity": %d}
                                """.formatted(productId, type, quantity)))
                .andExpect(status().isCreated());
    }
}
