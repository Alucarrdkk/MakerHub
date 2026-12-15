package be.makerhub.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import be.makerhub.IntegrationTest;

/**
 * Tableau de bord sur les données de démonstration : ses chiffres doivent être exactement ceux des pages
 * Prévisions, Bons de commande et Notifications (il ne fait qu'assembler leurs données), y compris le compteur
 * des bons à approuver et les notifications non lues visibles par chaque rôle.
 */
class DashboardIntegrationTest extends IntegrationTest {

    @Test
    void getDashboard_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/dashboard")).andExpect(status().isUnauthorized());
    }

    @Test
    void getDashboard_isConsistentWithForecastsOrdersAndNotifications() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        // Quelques notifications non lues, pour un compteur non nul
        mockMvc.perform(post("/api/notifications/check").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());

        String dashboard = getJson(bearer, "/api/dashboard");
        List<Map<String, Object>> forecasts = JsonPath.read(getJson(bearer, "/api/forecasts"), "$");
        // Liste paginée : on ne lit que les statuts utiles, chacun tenant dans une page
        List<Map<String, Object>> drafts = ordersWithStatus(bearer, "DRAFT");
        List<Map<String, Object>> awaiting = new ArrayList<>(ordersWithStatus(bearer, "VALIDATED"));
        awaiting.addAll(ordersWithStatus(bearer, "PARTIALLY_RECEIVED"));

        // Compteurs des prévisions
        assertThat(counter(dashboard, "outOfStock")).isEqualTo(countByStatus(forecasts, "OUT_OF_STOCK"));
        assertThat(counter(dashboard, "critical")).isEqualTo(countByStatus(forecasts, "CRITICAL"));
        assertThat(counter(dashboard, "toOrder")).isEqualTo(countByStatus(forecasts, "TO_ORDER"));
        // Seed : TPU rouge en rupture, ESP32 critique
        assertThat(counter(dashboard, "outOfStock")).isGreaterThanOrEqualTo(1);
        assertThat(counter(dashboard, "critical")).isGreaterThanOrEqualTo(1);

        // Compteurs des bons de commande
        assertThat(counter(dashboard, "draftOrders")).isEqualTo(drafts.size());
        assertThat(counter(dashboard, "pendingApprovalOrders"))
                .isEqualTo(ordersWithStatus(bearer, "PENDING_APPROVAL").size());
        assertThat(counter(dashboard, "ordersAwaitingDelivery")).isEqualTo(awaiting.size());
        long lateCount = awaiting.stream().filter(order -> Boolean.TRUE.equals(order.get("late"))).count();
        assertThat(counter(dashboard, "lateDeliveries")).isEqualTo(lateCount).isGreaterThanOrEqualTo(1);

        // Compteur des notifications
        long unread = ((Number) JsonPath.read(getJson(bearer, "/api/notifications/unread-count"), "$.count")).longValue();
        assertThat(counter(dashboard, "unreadNotifications")).isEqualTo(unread).isPositive();

        // Produits urgents : les premières prévisions non OK, dans l'ordre de la page Prévisions, 10 au plus
        List<Object> expectedCritical = forecasts.stream()
                .filter(forecast -> !"OK".equals(forecast.get("status")))
                .limit(DashboardService.MAX_CRITICAL_PRODUCTS)
                .map(forecast -> forecast.get("productId"))
                .toList();
        List<Object> criticalIds = JsonPath.read(dashboard, "$.criticalProducts[*].productId");
        assertThat(criticalIds).isEqualTo(expectedCritical).isNotEmpty();

        // Bons en cours : tous les bons attendus, par livraison prévue croissante
        List<Map<String, Object>> inProgress = JsonPath.read(dashboard, "$.ordersInProgress");
        assertThat(inProgress).extracting(order -> order.get("id"))
                .containsExactlyInAnyOrderElementsOf(awaiting.stream().map(order -> order.get("id")).toList());
        assertThat(inProgress).extracting(order -> (String) order.get("expectedDeliveryDate"))
                .isSortedAccordingTo(Comparator.naturalOrder());

        // Bons en retard : sous-ensemble en retard, les plus anciens d'abord
        List<Map<String, Object>> late = JsonPath.read(dashboard, "$.lateDeliveries");
        assertThat(late).hasSize((int) lateCount)
                .allMatch(order -> Boolean.TRUE.equals(order.get("late")));
        assertThat(late).extracting(order -> (String) order.get("expectedDeliveryDate"))
                .isSortedAccordingTo(Comparator.naturalOrder());
    }

    // ---------- Circuit d'approbation ----------

    /** Même compteur de bons à approuver pour les deux rôles, égal au filtre de la liste ; il suit une soumission. */
    @Test
    void pendingApprovalOrders_isTheSameForBothRolesAndFollowsASubmission() throws Exception {
        String storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long before = counter(getJson(storekeeper, "/api/dashboard"), "pendingApprovalOrders");
        assertThat(before).as("seed : un bon à approuver").isPositive()
                .isEqualTo(ordersWithStatus(storekeeper, "PENDING_APPROVAL").size());
        assertThat(counter(getJson(responsible, "/api/dashboard"), "pendingApprovalOrders")).isEqualTo(before);

        submitOrderOf705Euros(storekeeper);

        assertThat(counter(getJson(storekeeper, "/api/dashboard"), "pendingApprovalOrders")).isEqualTo(before + 1);
        assertThat(counter(getJson(responsible, "/api/dashboard"), "pendingApprovalOrders")).isEqualTo(before + 1);
    }

    /** Une demande d'approbation en attente n'est comptée que chez le responsable : les compteurs diffèrent. */
    @Test
    void unreadNotifications_differByRoleWhileARequestIsPending() throws Exception {
        String storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        String responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        List<Map<String, Object>> responsibleUnread = JsonPath.read(
                getJson(responsible, "/api/notifications?unreadOnly=true&size=100"), "$.content");
        long pendingRequests = responsibleUnread.stream()
                .filter(notification -> "APPROVAL_REQUESTED".equals(notification.get("type"))).count();
        assertThat(pendingRequests).as("seed : une demande non lue").isPositive();

        long storekeeperUnread = counter(getJson(storekeeper, "/api/dashboard"), "unreadNotifications");
        long responsibleUnreadCount = counter(getJson(responsible, "/api/dashboard"), "unreadNotifications");

        assertThat(responsibleUnreadCount).isEqualTo(storekeeperUnread + pendingRequests);
        // Chaque tableau de bord donne le même chiffre que la cloche de son rôle
        assertThat(responsibleUnreadCount).isEqualTo(unreadCount(responsible));
        assertThat(storekeeperUnread).isEqualTo(unreadCount(storekeeper));
    }

    /** Brouillon d'Atelier Fournitures de 300 panneaux MDF à 2,35 € (705,00 €), soumis à approbation. */
    private void submitOrderOf705Euros(String bearer) throws Exception {
        String created = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierIdByName(bearer, "Atelier Fournitures"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = ((Number) JsonPath.read(created, "$.id")).longValue();
        mockMvc.perform(post("/api/purchase-orders/%d/lines".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\": %d, \"quantity\": 300}".formatted(productIdBySku(bearer, "CON-MDF-3MM"))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/purchase-orders/%d/submit".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
    }

    private long unreadCount(String bearer) throws Exception {
        return ((Number) JsonPath.read(getJson(bearer, "/api/notifications/unread-count"), "$.count")).longValue();
    }

    private String getJson(String bearer, String url) throws Exception {
        return mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** Tous les bons d'un statut : une seule page de 100 (la taille maximale), dont on vérifie qu'elle suffit. */
    private List<Map<String, Object>> ordersWithStatus(String bearer, String status) throws Exception {
        String page = getJson(bearer, "/api/purchase-orders?size=100&status=" + status);
        assertThat(((Number) JsonPath.read(page, "$.totalElements")).longValue()).isLessThanOrEqualTo(100);
        return JsonPath.read(page, "$.content");
    }

    private static long counter(String dashboard, String name) {
        return ((Number) JsonPath.read(dashboard, "$.counters." + name)).longValue();
    }

    private static long countByStatus(List<Map<String, Object>> items, String status) {
        return items.stream().filter(item -> status.equals(item.get("status"))).count();
    }
}
