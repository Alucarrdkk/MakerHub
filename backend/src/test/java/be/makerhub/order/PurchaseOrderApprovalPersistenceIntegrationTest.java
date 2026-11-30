package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.IntegrationTest;

/**
 * Ce que chaque action du circuit ENREGISTRE réellement en base, relu en SQL après validation de sa transaction.
 *
 * Pourquoi hors de la transaction de test (NOT_SUPPORTED) : le marquage automatique des notifications est une
 * mise à jour en masse exécutée dans la transaction de l'action, sans vider le contexte de persistance
 * (pas de clearAutomatically). Dans une transaction de test unique, une erreur à ce sujet (bon détaché, statut
 * jamais écrit) resterait invisible ; ici chaque requête valide sa propre transaction, comme en production.
 * Les données sont donc réellement écrites : le bon créé est supprimé après chaque test (ses notifications
 * disparaissent avec lui, ON DELETE CASCADE).
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PurchaseOrderApprovalPersistenceIntegrationTest extends IntegrationTest {

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String storekeeper;
    private String responsible;
    private long orderId;

    /** Bon de 705,00 € (300 panneaux MDF d'Atelier Fournitures) soumis par le magasinier par l'API. */
    @BeforeEach
    void submitAnOrder() throws Exception {
        storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        Long supplierId = jdbcTemplate.queryForObject(
                "SELECT id FROM suppliers WHERE name = 'Atelier Fournitures'", Long.class);
        Long productId = jdbcTemplate.queryForObject("SELECT id FROM products WHERE sku = 'CON-MDF-3MM'", Long.class);
        orderId = purchaseOrderService.create(supplierId, MAGASINIER).id();
        purchaseOrderService.addLine(orderId, productId, 300);
        action(storekeeper, "submit").andExpect(status().isOk());
    }

    @AfterEach
    void deleteTheOrder() {
        jdbcTemplate.update("DELETE FROM purchase_orders WHERE id = ?", orderId);
    }

    @Test
    void submit_isSavedWithItsAuthorAndARequestForResponsiblesOnly() {
        Map<String, Object> order = orderRow();
        assertThat(order.get("status")).isEqualTo("PENDING_APPROVAL");
        assertThat(order.get("submitted_at")).isNotNull();
        assertThat(order.get("submitted_by")).isEqualTo(userId(MAGASINIER));
        assertThat(order.get("validated_at")).isNull();

        assertThat(notification("APPROVAL_REQUESTED"))
                .containsEntry("target_role", "RESPONSABLE")
                .containsEntry("is_read", false);
    }

    @Test
    void approve_isSavedAndTheRequestIsMarkedRead() throws Exception {
        action(responsible, "approve").andExpect(status().isOk());

        Map<String, Object> order = orderRow();
        assertThat(order.get("status")).isEqualTo("VALIDATED");
        assertThat(order.get("validated_at")).isNotNull();
        assertThat(order.get("validated_by")).isEqualTo(userId(RESPONSABLE));
        assertThat(order.get("expected_delivery_date")).isNotNull();
        assertThat(notification("APPROVAL_REQUESTED")).containsEntry("is_read", true);
        assertThat(notification("ORDER_APPROVED"))
                .containsEntry("target_role", "MAGASINIER")
                .containsEntry("is_read", false);
    }

    @Test
    void reject_isSavedWithTheReasonAndTheRequestIsMarkedRead() throws Exception {
        mockMvc.perform(post("/api/purchase-orders/%d/reject".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, responsible)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"  Trop de panneaux  \"}"))
                .andExpect(status().isOk());

        Map<String, Object> order = orderRow();
        assertThat(order.get("status")).isEqualTo("DRAFT");
        assertThat(order.get("rejection_reason")).isEqualTo("Trop de panneaux");
        assertThat(order.get("rejected_at")).isNotNull();
        assertThat(order.get("rejected_by")).isEqualTo(userId(RESPONSABLE));
        // Historique de la soumission conservé
        assertThat(order.get("submitted_by")).isEqualTo(userId(MAGASINIER));
        assertThat(notification("APPROVAL_REQUESTED")).containsEntry("is_read", true);
        assertThat(notification("ORDER_REJECTED"))
                .containsEntry("target_role", "MAGASINIER")
                .containsEntry("is_read", false);
    }

    @Test
    void withdraw_isSavedAndTheRequestIsMarkedRead() throws Exception {
        action(storekeeper, "withdraw").andExpect(status().isOk());

        assertThat(orderRow()).containsEntry("status", "DRAFT");
        assertThat(notification("APPROVAL_REQUESTED")).containsEntry("is_read", true);
        assertThat(countNotifications()).isEqualTo(1);
    }

    /** Nouvelle soumission après un refus : statut enregistré, refus marqué lu, nouvelle demande non lue. */
    @Test
    void resubmitAfterRejection_isSavedAndMarksTheRejectionRead() throws Exception {
        mockMvc.perform(post("/api/purchase-orders/%d/reject".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, responsible)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Vérifier le prix\"}"))
                .andExpect(status().isOk());

        action(storekeeper, "submit").andExpect(status().isOk());

        assertThat(orderRow()).containsEntry("status", "PENDING_APPROVAL");
        assertThat(notification("ORDER_REJECTED")).containsEntry("is_read", true);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM notifications
                WHERE purchase_order_id = ? AND type = 'APPROVAL_REQUESTED' AND NOT is_read
                """, Integer.class, orderId)).isEqualTo(1);
    }

    private ResultActions action(String bearer, String action) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/%s".formatted(orderId, action))
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private Map<String, Object> orderRow() {
        return jdbcTemplate.queryForMap("SELECT * FROM purchase_orders WHERE id = ?", orderId);
    }

    /** La notification la plus récente de ce type pour le bon. */
    private Map<String, Object> notification(String type) {
        return jdbcTemplate.queryForMap("""
                SELECT * FROM notifications WHERE purchase_order_id = ? AND type = ?
                ORDER BY id DESC LIMIT 1
                """, orderId, type);
    }

    private int countNotifications() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM notifications WHERE purchase_order_id = ?",
                Integer.class, orderId);
    }

    private long userId(String username) {
        return jdbcTemplate.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
    }
}
