package be.makerhub.order;

import static be.makerhub.order.OrderTestData.APPROVAL_THRESHOLD;
import static be.makerhub.order.OrderTestData.AUTHOR;
import static be.makerhub.order.OrderTestData.NOW;
import static be.makerhub.order.OrderTestData.RESPONSIBLE;
import static be.makerhub.order.OrderTestData.addLine;
import static be.makerhub.order.OrderTestData.draft;
import static be.makerhub.order.OrderTestData.product;
import static be.makerhub.order.OrderTestData.supplier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ForbiddenActionException;
import be.makerhub.common.InvalidRequestException;
import be.makerhub.product.Product;
import be.makerhub.supplier.Supplier;

/**
 * Règles du circuit d'approbation portées par l'entité PurchaseOrder : validation selon le seuil et le rôle,
 * soumission, approbation, refus, retrait, annulation. Seuil de 500,00 € (celui des tests).
 *
 * Montants utilisés (panneaux MDF à 2,35 €) : 100 panneaux = 235,00 € (sous le seuil) ; 300 panneaux = 705,00 €
 * (au-delà). Pour l'égalité au seuil : 50 articles à 10,00 € = 500,00 € pile.
 */
class PurchaseOrderApprovalTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    private static final LocalDate EXPECTED_DELIVERY = TODAY.plusDays(6);
    private static final Instant LATER = NOW.plusSeconds(3_600);

    private final Supplier supplier = supplier(1L, "Atelier Fournitures", 6);
    private final Supplier otherSupplier = supplier(2L, "Visserie Express", 2);
    private final Product mdf = product(10L, "Panneau MDF", supplier, 40, 15, 10, "2.35");

    // ---------- Validation directe ----------

    @Test
    void validate_byStorekeeperUnderTheThreshold_isAllowedAndRecordsTheValidator() {
        PurchaseOrder order = orderWith(100);

        order.validate(AUTHOR, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD);

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        assertThat(order.getValidatedBy()).isSameAs(AUTHOR);
        assertThat(order.getValidatedAt()).isEqualTo(NOW);
        assertThat(order.getExpectedDeliveryDate()).isEqualTo(EXPECTED_DELIVERY);
    }

    @Test
    void validate_byStorekeeperAboveTheThreshold_isForbiddenAndChangesNothing() {
        PurchaseOrder order = orderWith(300);

        assertThatThrownBy(() -> order.validate(AUTHOR, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD))
                .isInstanceOf(ForbiddenActionException.class)
                .hasMessage("Le bon BC-2026-0005 s'élève à 705,00 €, au-delà du seuil d'approbation de "
                        + "500,00 € : seul un responsable peut le valider. Soumettez-le à son approbation.");
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
        assertThat(order.getValidatedAt()).isNull();
        assertThat(order.getValidatedBy()).isNull();
    }

    /** Pour le responsable, valider = approuver : pas de passage obligé par « à approuver ». */
    @Test
    void validate_byResponsibleAboveTheThreshold_isAllowed() {
        PurchaseOrder order = orderWith(300);

        order.validate(RESPONSIBLE, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD);

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        assertThat(order.getValidatedBy()).isSameAs(RESPONSIBLE);
    }

    /** « Au-delà » = strictement supérieur : un bon de 500,00 € pile se valide directement. */
    @Test
    void validate_exactlyAtTheThreshold_needsNoApproval() {
        PurchaseOrder order = draft(5L, supplier);
        addLine(order, 1L, product(11L, "Bobine", supplier, 0, 0, 1, "10.00"), 50, null);

        assertThat(order.requiresApproval(APPROVAL_THRESHOLD)).isFalse();
        order.validate(AUTHOR, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
    }

    /** Ordre des contrôles : un bon déjà validé renvoie toujours 409, même pour un magasinier au-delà du seuil. */
    @Test
    void validate_alreadyValidatedOrderAboveTheThreshold_byStorekeeper_isAConflictNotAForbidden() {
        PurchaseOrder order = orderWith(300);
        order.validate(RESPONSIBLE, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD);

        assertThatThrownBy(() -> order.validate(AUTHOR, LATER, EXPECTED_DELIVERY, APPROVAL_THRESHOLD))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « validé » : seul un brouillon peut être validé");
    }

    @Test
    void validate_pendingApprovalOrder_isRefused() {
        PurchaseOrder order = submittedOrder();

        assertThatThrownBy(() -> order.validate(RESPONSIBLE, LATER, EXPECTED_DELIVERY, APPROVAL_THRESHOLD))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « à approuver » : seul un brouillon peut être validé");
    }

    // ---------- Soumission ----------

    @Test
    void submit_aboveTheThreshold_waitsForApprovalAndRecordsTheSubmitter() {
        PurchaseOrder order = orderWith(300);

        order.submitForApproval(AUTHOR, NOW, APPROVAL_THRESHOLD);

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.PENDING_APPROVAL);
        assertThat(order.getSubmittedBy()).isSameAs(AUTHOR);
        assertThat(order.getSubmittedAt()).isEqualTo(NOW);
        // Pas encore validé : ni date de validation, ni livraison attendue
        assertThat(order.getValidatedAt()).isNull();
        assertThat(order.getExpectedDeliveryDate()).isNull();
        assertThat(order.isLate(TODAY.plusYears(1))).isFalse();
    }

    @Test
    void submit_underOrAtTheThreshold_isRefused() {
        PurchaseOrder order = orderWith(100);

        assertThatThrownBy(() -> order.submitForApproval(AUTHOR, NOW, APPROVAL_THRESHOLD))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 s'élève à 235,00 €, sans dépasser le seuil d'approbation de "
                        + "500,00 € : validez-le directement.");
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
        assertThat(order.getSubmittedAt()).isNull();
    }

    @Test
    void submit_emptyOrder_isRefused() {
        PurchaseOrder order = draft(5L, supplier);

        assertThatThrownBy(() -> order.submitForApproval(AUTHOR, NOW, BigDecimal.ZERO))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 ne contient aucune ligne : il ne peut pas être soumis à approbation");
    }

    @Test
    void submit_whenAProductChangedSupplier_isRefused() {
        PurchaseOrder order = orderWith(300);
        mdf.setSupplier(otherSupplier);

        assertThatThrownBy(() -> order.submitForApproval(AUTHOR, NOW, APPROVAL_THRESHOLD))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le produit « Panneau MDF » n'est pas fourni par Atelier Fournitures : il ne peut pas "
                        + "figurer dans ce bon");
    }

    @Test
    void submit_orderAlreadyPending_isRefused() {
        PurchaseOrder order = submittedOrder();

        assertThatThrownBy(() -> order.submitForApproval(AUTHOR, LATER, APPROVAL_THRESHOLD))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « à approuver » : seul un brouillon peut être soumis "
                        + "à approbation");
    }

    /** Un bon à approuver n'est plus modifiable ni supprimable : il faut d'abord retirer la demande. */
    @Test
    void pendingApprovalOrder_cannotBeModifiedNorDeleted() {
        PurchaseOrder order = submittedOrder();
        String expected = "Le bon BC-2026-0005 a le statut « à approuver » : seul un brouillon peut être modifié "
                + "ou supprimé";

        assertThatThrownBy(() -> order.changeLineQuantity(1L, 10)).hasMessage(expected);
        assertThatThrownBy(() -> order.removeLine(1L)).hasMessage(expected);
        assertThatThrownBy(order::requireDraft).hasMessage(expected);
        assertThatThrownBy(order::requireExportable).isInstanceOf(BusinessRuleException.class);
    }

    // ---------- Approbation ----------

    @Test
    void approve_pendingOrder_isValidatedByTheApprover() {
        PurchaseOrder order = submittedOrder();

        order.approve(RESPONSIBLE, LATER, EXPECTED_DELIVERY);

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        assertThat(order.getValidatedBy()).isSameAs(RESPONSIBLE);
        assertThat(order.getValidatedAt()).isEqualTo(LATER);
        assertThat(order.getExpectedDeliveryDate()).isEqualTo(EXPECTED_DELIVERY);
        // La soumission reste visible (historique)
        assertThat(order.getSubmittedBy()).isSameAs(AUTHOR);
    }

    /** Un produit a pu changer de fournisseur pendant l'attente : le bon ne doit pas partir avec lui. */
    @Test
    void approve_whenAProductChangedSupplierDuringTheWait_isRefused() {
        PurchaseOrder order = submittedOrder();
        mdf.setSupplier(otherSupplier);

        assertThatThrownBy(() -> order.approve(RESPONSIBLE, LATER, EXPECTED_DELIVERY))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le produit « Panneau MDF » n'est pas fourni par Atelier Fournitures");
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.PENDING_APPROVAL);
    }

    @Test
    void approve_draft_isRefused() {
        PurchaseOrder order = orderWith(300);

        assertThatThrownBy(() -> order.approve(RESPONSIBLE, NOW, EXPECTED_DELIVERY))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « brouillon » : seul un bon à approuver peut être approuvé");
    }

    // ---------- Refus ----------

    @Test
    void reject_pendingOrder_returnsToDraftWithTheReasonAndKeepsTheSubmission() {
        PurchaseOrder order = submittedOrder();

        order.reject(RESPONSIBLE, LATER, "Trop de panneaux pour ce projet");

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
        assertThat(order.getRejectedBy()).isSameAs(RESPONSIBLE);
        assertThat(order.getRejectedAt()).isEqualTo(LATER);
        assertThat(order.getRejectionReason()).isEqualTo("Trop de panneaux pour ce projet");
        assertThat(order.getSubmittedAt()).isEqualTo(NOW);
        assertThat(order.getSubmittedBy()).isSameAs(AUTHOR);
        // Redevenu brouillon : de nouveau modifiable
        order.changeLineQuantity(1L, 100);
        assertThat(order.requiresApproval(APPROVAL_THRESHOLD)).isFalse();
    }

    /** Garde-fou de l'entité, même si la requête HTTP a déjà refusé un motif vide. */
    @Test
    void reject_withBlankReason_isAnInvalidRequest() {
        PurchaseOrder order = submittedOrder();

        assertThatThrownBy(() -> order.reject(RESPONSIBLE, LATER, "   "))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Le motif du refus est obligatoire");
        assertThatThrownBy(() -> order.reject(RESPONSIBLE, LATER, null))
                .isInstanceOf(InvalidRequestException.class);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.PENDING_APPROVAL);
        assertThat(order.getRejectedAt()).isNull();
    }

    @Test
    void reject_validatedOrder_isRefused() {
        PurchaseOrder order = submittedOrder();
        order.approve(RESPONSIBLE, LATER, EXPECTED_DELIVERY);

        assertThatThrownBy(() -> order.reject(RESPONSIBLE, LATER, "Motif"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « validé » : seul un bon à approuver peut être refusé");
    }

    /** Le dernier refus reste en base après une approbation ultérieure : c'est une trace. */
    @Test
    void approve_afterAPreviousRejection_keepsTheRejectionAsATrace() {
        PurchaseOrder order = submittedOrder();
        order.reject(RESPONSIBLE, LATER, "Motif");
        order.submitForApproval(AUTHOR, LATER.plusSeconds(60), APPROVAL_THRESHOLD);

        order.approve(RESPONSIBLE, LATER.plusSeconds(120), EXPECTED_DELIVERY);

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        assertThat(order.getRejectionReason()).isEqualTo("Motif");
        // La nouvelle soumission a remplacé la précédente
        assertThat(order.getSubmittedAt()).isEqualTo(LATER.plusSeconds(60));
    }

    // ---------- Retrait ----------

    @Test
    void withdraw_pendingOrder_returnsToDraftAndKeepsTheSubmission() {
        PurchaseOrder order = submittedOrder();

        order.withdrawSubmission();

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
        assertThat(order.getSubmittedAt()).isEqualTo(NOW);
        assertThat(order.getSubmittedBy()).isSameAs(AUTHOR);
        assertThat(order.getRejectedAt()).isNull();
    }

    @Test
    void withdraw_draft_isRefused() {
        PurchaseOrder order = orderWith(300);

        assertThatThrownBy(order::withdrawSubmission)
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « brouillon » : seule une demande d'approbation en "
                        + "attente peut être retirée");
    }

    // ---------- Annulation ----------

    /** Seul un bon validé s'annule : un bon à approuver se retire ou se refuse. */
    @Test
    void cancel_pendingApprovalOrder_isRefused_butAnApprovedOrderCanBeCancelled() {
        PurchaseOrder order = submittedOrder();

        assertThatThrownBy(order::cancel)
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « à approuver » : seul un bon validé");

        order.approve(RESPONSIBLE, LATER, EXPECTED_DELIVERY);
        order.cancel();
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.CANCELLED);
    }

    @Test
    void pendingApproval_isNeitherAwaitingDeliveryNorExportableButInPreparation() {
        assertThat(PurchaseOrderStatus.PENDING_APPROVAL.isAwaitingDelivery()).isFalse();
        assertThat(PurchaseOrderStatus.PENDING_APPROVAL.isExportable()).isFalse();
        assertThat(PurchaseOrderStatus.IN_PREPARATION)
                .containsExactlyInAnyOrder(PurchaseOrderStatus.DRAFT, PurchaseOrderStatus.PENDING_APPROVAL);
    }

    // ---------- Matrice : chaque action du circuit depuis chaque statut ----------

    /** Valider : permis depuis un brouillon seulement (le responsable, pour ne tester que le statut). */
    @ParameterizedTest
    @EnumSource(value = PurchaseOrderStatus.class, names = "DRAFT", mode = EnumSource.Mode.EXCLUDE)
    void validate_fromAnyStatusButDraft_isRefused(PurchaseOrderStatus status) {
        PurchaseOrder order = orderInStatus(status);

        assertRefusedKeepingStatus(order, status,
                () -> order.validate(RESPONSIBLE, LATER, EXPECTED_DELIVERY, APPROVAL_THRESHOLD));
    }

    @ParameterizedTest
    @EnumSource(value = PurchaseOrderStatus.class, names = "DRAFT", mode = EnumSource.Mode.EXCLUDE)
    void submit_fromAnyStatusButDraft_isRefused(PurchaseOrderStatus status) {
        PurchaseOrder order = orderInStatus(status);

        assertRefusedKeepingStatus(order, status, () -> order.submitForApproval(AUTHOR, LATER, APPROVAL_THRESHOLD));
    }

    @ParameterizedTest
    @EnumSource(value = PurchaseOrderStatus.class, names = "PENDING_APPROVAL", mode = EnumSource.Mode.EXCLUDE)
    void approve_fromAnyStatusButPendingApproval_isRefused(PurchaseOrderStatus status) {
        PurchaseOrder order = orderInStatus(status);

        assertRefusedKeepingStatus(order, status, () -> order.approve(RESPONSIBLE, LATER, EXPECTED_DELIVERY));
    }

    @ParameterizedTest
    @EnumSource(value = PurchaseOrderStatus.class, names = "PENDING_APPROVAL", mode = EnumSource.Mode.EXCLUDE)
    void reject_fromAnyStatusButPendingApproval_isRefused(PurchaseOrderStatus status) {
        PurchaseOrder order = orderInStatus(status);

        assertRefusedKeepingStatus(order, status, () -> order.reject(RESPONSIBLE, LATER, "Motif"));
    }

    @ParameterizedTest
    @EnumSource(value = PurchaseOrderStatus.class, names = "PENDING_APPROVAL", mode = EnumSource.Mode.EXCLUDE)
    void withdraw_fromAnyStatusButPendingApproval_isRefused(PurchaseOrderStatus status) {
        PurchaseOrder order = orderInStatus(status);

        assertRefusedKeepingStatus(order, status, order::withdrawSubmission);
    }

    /** Bon de 705,00 € amené dans le statut demandé par les transitions réelles de l'entité. */
    private PurchaseOrder orderInStatus(PurchaseOrderStatus status) {
        PurchaseOrder order = orderWith(300);
        switch (status) {
            case DRAFT -> { }
            case PENDING_APPROVAL -> order.submitForApproval(AUTHOR, NOW, APPROVAL_THRESHOLD);
            case VALIDATED -> order.validate(RESPONSIBLE, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD);
            case PARTIALLY_RECEIVED -> {
                order.validate(RESPONSIBLE, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD);
                order.receive(Map.of(1L, 100));
            }
            case RECEIVED -> {
                order.validate(RESPONSIBLE, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD);
                order.receive(Map.of(1L, 300));
            }
            case CANCELLED -> {
                order.validate(RESPONSIBLE, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD);
                order.cancel();
            }
            case CLOSED -> {
                order.validate(RESPONSIBLE, NOW, EXPECTED_DELIVERY, APPROVAL_THRESHOLD);
                order.receive(Map.of(1L, 100));
                order.close();
            }
        }
        assertThat(order.getStatus()).isEqualTo(status);
        return order;
    }

    /** Refus 409 dont le message cite le statut actuel ; le statut ne change pas. */
    private static void assertRefusedKeepingStatus(PurchaseOrder order, PurchaseOrderStatus status, Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « " + status.getLabel() + " » : ");
        assertThat(order.getStatus()).isEqualTo(status);
    }

    /** Brouillon n° 5 avec une ligne de panneaux MDF (ligne n° 1). */
    private PurchaseOrder orderWith(int mdfQuantity) {
        PurchaseOrder order = draft(5L, supplier);
        addLine(order, 1L, mdf, mdfQuantity, null);
        return order;
    }

    /** Bon de 705,00 € soumis par le magasinier à l'instant NOW. */
    private PurchaseOrder submittedOrder() {
        PurchaseOrder order = orderWith(300);
        order.submitForApproval(AUTHOR, NOW, APPROVAL_THRESHOLD);
        return order;
    }
}
