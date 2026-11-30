package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import be.makerhub.IntegrationTest;

/**
 * Contraintes SQL du circuit d'approbation (migration V8), testées directement en SQL sur le vrai PostgreSQL :
 * elles protègent la base même si l'application avait un défaut. Une violation par test (une erreur SQL
 * interrompt la transaction de test, annulée à la fin).
 */
class PurchaseOrderApprovalTableIntegrationTest extends IntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ---------- Bons de commande ----------

    @Test
    void pendingApprovalOrderWithSubmissionDate_isAccepted() {
        insertOrder("TST-V8-01", "PENDING_APPROVAL", "now()", null, null);

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM purchase_orders WHERE reference = 'TST-V8-01'",
                String.class)).isEqualTo("PENDING_APPROVAL");
    }

    @Test
    void pendingApprovalOrderWithoutSubmissionDate_isRefused() {
        assertViolates("ck_purchase_orders_submission",
                () -> insertOrder("TST-V8-02", "PENDING_APPROVAL", null, null, null));
    }

    /** Un bon à approuver n'est pas encore validé : il n'a ni date de validation ni livraison prévue. */
    @Test
    void validatedOrderWithoutValidationDates_isStillRefused() {
        assertViolates("ck_purchase_orders_validation_dates",
                () -> insertOrder("TST-V8-03", "VALIDATED", "now()", null, null));
    }

    @Test
    void unknownStatus_isRefused() {
        assertViolates("ck_purchase_orders_status", () -> insertOrder("TST-V8-04", "APPROVED", "now()", null, null));
    }

    @Test
    void rejectionReasonWithoutRejectionDate_isRefused() {
        assertViolates("ck_purchase_orders_rejection",
                () -> insertOrder("TST-V8-05", "DRAFT", null, null, "Trop cher"));
    }

    @Test
    void rejectionDateWithoutReason_isRefused() {
        assertViolates("ck_purchase_orders_rejection",
                () -> insertOrder("TST-V8-06", "DRAFT", null, "now()", null));
    }

    @Test
    void blankRejectionReason_isRefused() {
        assertViolates("ck_purchase_orders_rejection_reason",
                () -> insertOrder("TST-V8-07", "DRAFT", null, "now()", "   "));
    }

    @Test
    void rejectionReasonLongerThan500Characters_isRefused() {
        assertThatThrownBy(() -> insertOrder("TST-V8-08", "DRAFT", null, "now()", "x".repeat(501)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Supprimer le compte de l'auteur d'une soumission garde le bon, sans auteur (ON DELETE SET NULL). */
    @Test
    void deletingTheSubmitter_keepsTheOrderWithoutSubmitter() {
        jdbcTemplate.update("INSERT INTO users (username, password_hash, full_name, role) "
                + "VALUES ('soumetteur.temporaire', 'x', 'Soumetteur Temporaire', 'MAGASINIER')");
        long submitter = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = 'soumetteur.temporaire'", Long.class);
        insertOrder("TST-V8-09", "PENDING_APPROVAL", "now()", null, null);
        jdbcTemplate.update("UPDATE purchase_orders SET submitted_by = ? WHERE reference = 'TST-V8-09'", submitter);

        jdbcTemplate.update("DELETE FROM users WHERE id = ?", submitter);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT submitted_by FROM purchase_orders WHERE reference = 'TST-V8-09'", Long.class)).isNull();
    }

    // ---------- Notifications ----------

    @Test
    void approvalNotificationForResponsibles_isAccepted() {
        insertNotification("APPROVAL_REQUESTED", "RESPONSABLE");
    }

    /** NULL = visible par tous : les types existants restent sans destinataire. */
    @Test
    void notificationWithoutTargetRole_isAccepted() {
        insertNotification("LATE_DELIVERY", null);
    }

    @Test
    void unknownTargetRole_isRefused() {
        assertViolates("ck_notifications_target_role", () -> insertNotification("ORDER_APPROVED", "DIRECTEUR"));
    }

    @Test
    void unknownNotificationType_isRefused() {
        assertViolates("ck_notifications_type", () -> insertNotification("ORDER_CANCELLED", "MAGASINIER"));
    }

    // ---------- Outils ----------

    /** Bon d'Atelier Fournitures sans ligne ; dates passées comme expressions SQL (null = colonne vide). */
    private void insertOrder(String reference, String status, String submittedAt, String rejectedAt, String reason) {
        jdbcTemplate.update("""
                INSERT INTO purchase_orders (reference, supplier_id, status, submitted_at, rejected_at, rejection_reason)
                VALUES (?, (SELECT id FROM suppliers WHERE name = 'Atelier Fournitures'), ?, %s, %s, ?)
                """.formatted(sqlOrNull(submittedAt), sqlOrNull(rejectedAt)), reference, status, reason);
    }

    /** Notification liée au bon à approuver du seed. */
    private void insertNotification(String type, String targetRole) {
        jdbcTemplate.update("""
                INSERT INTO notifications (type, message, purchase_order_id, target_role)
                VALUES (?, 'Message de test',
                        (SELECT id FROM purchase_orders WHERE status = 'PENDING_APPROVAL' ORDER BY id LIMIT 1), ?)
                """, type, targetRole);
    }

    private static String sqlOrNull(String expression) {
        return expression == null ? "NULL" : expression;
    }

    /** Nom entre guillemets, comme dans le message de PostgreSQL : « _rejection » ne se confond pas avec « _rejection_reason ». */
    private static void assertViolates(String constraint, Runnable statement) {
        assertThatThrownBy(statement::run)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("\"" + constraint + "\"");
    }
}
