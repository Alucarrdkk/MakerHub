package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import be.makerhub.IntegrationTest;

/**
 * Circuit d'approbation des bons de commande par l'API, avec les deux comptes de démo, sur une vraie base :
 * droits par route et ordre des contrôles (route 403 → bon 404 → entité 409 puis 403), validation selon le
 * seuil, soumission, retrait, refus (motif), correction, nouvelle soumission, approbation, annulation, champs
 * des DTO et notifications ciblées par rôle. Seuil des tests : 500,00 € (valeur d'origine des paramètres de gestion, migration V9).
 *
 * Montants (fournisseur Atelier Fournitures, délai 6 jours) : 300 panneaux MDF à 2,35 € = 705,00 € (au-delà du
 * seuil) ; 100 panneaux = 235,00 € (sous le seuil) ; 10 plateaux PEI à 29,00 € + 175 forets à 1,20 € = 500,00 €
 * pile. Le seed contient déjà un bon à approuver et sa notification : les compteurs sont comparés en relatif et
 * les notifications filtrées par bon. Chaque test est annulé à la fin (rollback).
 */
class PurchaseOrderApprovalIntegrationTest extends IntegrationTest {

    /** Espace insécable : FrenchFormat.amount l'écrit entre le nombre et « € ». */
    private static final String NBSP = " ";
    private static final String ROUTE_FORBIDDEN = "Accès refusé : droits insuffisants";
    private static final long UNKNOWN_ID = 999_999L;

    @Autowired
    private Clock clock;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    private String storekeeper;
    private String responsible;

    @BeforeEach
    void logIn() throws Exception {
        storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
    }

    // ---------- Droits par route et ordre des contrôles ----------

    @Test
    void approvalActions_withoutToken_return401() throws Exception {
        for (String action : List.of("validate", "submit", "withdraw", "approve", "reject", "cancel")) {
            mockMvc.perform(post("/api/purchase-orders/1/" + action)).andExpect(status().isUnauthorized());
        }
    }

    /** Approuver, refuser, annuler : 403 pour le magasinier, bon inchangé. */
    @Test
    void storekeeper_approveRejectCancel_return403AndChangeNothing() throws Exception {
        long orderId = submittedOrder();

        action(storekeeper, orderId, "approve")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ROUTE_FORBIDDEN));
        reject(storekeeper, orderId, "{\"reason\": \"Trop cher\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ROUTE_FORBIDDEN));
        action(storekeeper, orderId, "cancel")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ROUTE_FORBIDDEN));

        detail(storekeeper, orderId).andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));
    }

    /** La route est vérifiée AVANT la lecture du bon : un magasinier reçoit 403, jamais 404. */
    @Test
    void storekeeper_onUnknownOrder_gets403BeforeTheOrderIsRead() throws Exception {
        action(storekeeper, UNKNOWN_ID, "approve").andExpect(status().isForbidden());
        reject(storekeeper, UNKNOWN_ID, "{\"reason\": \"Motif\"}").andExpect(status().isForbidden());
        action(storekeeper, UNKNOWN_ID, "cancel").andExpect(status().isForbidden());
    }

    /** Un refus de route passe même avant la validation du corps : pas de 400 pour un magasinier. */
    @Test
    void storekeeper_rejectWithInvalidBody_gets403Not400() throws Exception {
        long orderId = submittedOrder();

        reject(storekeeper, orderId, "{\"reason\": \"\"}").andExpect(status().isForbidden());
    }

    /** Un magasinier qui annule un brouillon reçoit 403 (route), pas 409 (statut). */
    @Test
    void storekeeper_cancelDraft_gets403NotA409() throws Exception {
        long orderId = draftWithMdf(storekeeper, 10);

        action(storekeeper, orderId, "cancel").andExpect(status().isForbidden());
    }

    /** Route permise : le bon est ensuite cherché (404) pour chaque action du circuit. */
    @Test
    void allowedRole_onUnknownOrder_gets404() throws Exception {
        for (String action : List.of("validate", "submit", "withdraw", "approve", "cancel")) {
            action(responsible, UNKNOWN_ID, action)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Bon de commande introuvable (id " + UNKNOWN_ID + ")"));
        }
        reject(responsible, UNKNOWN_ID, "{\"reason\": \"Motif\"}").andExpect(status().isNotFound());
        action(storekeeper, UNKNOWN_ID, "submit").andExpect(status().isNotFound());
        action(storekeeper, UNKNOWN_ID, "withdraw").andExpect(status().isNotFound());
    }

    // ---------- Validation directe selon le seuil ----------

    @Test
    void validate_aboveThresholdByStorekeeper_returns403WithTheFrenchMessage_andStaysDraft() throws Exception {
        long orderId = draftWithMdf(storekeeper, 300);
        String reference = referenceOf(orderId);

        action(storekeeper, orderId, "validate")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Le bon " + reference + " s'élève à 705,00" + NBSP
                        + "€, au-delà du seuil d'approbation de 500,00" + NBSP + "€ : seul un responsable peut le "
                        + "valider. Soumettez-le à son approbation."));

        detail(storekeeper, orderId)
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.validatedAt").value(nullValue()))
                .andExpect(jsonPath("$.validatedByName").value(nullValue()));
    }

    /** Pour le responsable, valider au-delà du seuil = approuver : 200, il est enregistré comme validateur. */
    @Test
    void validate_aboveThresholdByResponsible_returns200AndRecordsHim() throws Exception {
        long orderId = draftWithMdf(storekeeper, 300);

        action(responsible, orderId, "validate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.validatedByName").value("Rita Responsable"))
                .andExpect(jsonPath("$.validatedAt").value(notNullValue()))
                .andExpect(jsonPath("$.expectedDeliveryDate").value(today().plusDays(6).toString()))
                .andExpect(jsonPath("$.submittedAt").value(nullValue()))
                .andExpect(jsonPath("$.approvalRequired").value(true));
    }

    /** Ordre des contrôles de l'entité : statut (409) avant rôle et montant (403). */
    @Test
    void validate_alreadyValidatedAboveThresholdByStorekeeper_returns409NotA403() throws Exception {
        long orderId = draftWithMdf(storekeeper, 300);
        action(responsible, orderId, "validate").andExpect(status().isOk());

        action(storekeeper, orderId, "validate")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId)
                        + " a le statut « validé » : seul un brouillon peut être validé"));
    }

    @Test
    void validate_underThresholdByStorekeeper_returns200AndRecordsHim() throws Exception {
        long orderId = draftWithMdf(storekeeper, 100);

        action(storekeeper, orderId, "validate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.validatedByName").value("Marc Magasinier"))
                .andExpect(jsonPath("$.approvalRequired").value(false));
    }

    /** « Au-delà » = strictement supérieur : 500,00 € pile se valide directement et ne se soumet pas. */
    @Test
    void orderOfExactlyTheThreshold_isValidatedByStorekeeper_andCannotBeSubmitted() throws Exception {
        long orderId = orderOfExactly500Euros();
        detail(storekeeper, orderId)
                .andExpect(jsonPath("$.totalAmount").value(500.0))
                .andExpect(jsonPath("$.approvalRequired").value(false));

        action(storekeeper, orderId, "submit")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId) + " s'élève à 500,00" + NBSP
                        + "€, sans dépasser le seuil d'approbation de 500,00" + NBSP + "€ : validez-le directement."));
        action(storekeeper, orderId, "validate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"));
    }

    // ---------- Soumission ----------

    @Test
    void submit_underThreshold_returns409WithTheFrenchMessage() throws Exception {
        long orderId = draftWithMdf(storekeeper, 100);

        action(storekeeper, orderId, "submit")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId) + " s'élève à 235,00" + NBSP
                        + "€, sans dépasser le seuil d'approbation de 500,00" + NBSP + "€ : validez-le directement."));
        detail(storekeeper, orderId).andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void submit_emptyOrder_returns409() throws Exception {
        long orderId = createDraft(storekeeper);

        action(storekeeper, orderId, "submit")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId)
                        + " ne contient aucune ligne : il ne peut pas être soumis à approbation"));
    }

    /** Soumis : statut, auteur et date, champs du DTO ; la demande n'est visible que par les responsables. */
    @Test
    void submit_aboveThreshold_waitsForApprovalAndNotifiesOnlyResponsibles() throws Exception {
        long orderId = draftWithMdf(storekeeper, 300);
        long responsibleUnreadBefore = unreadCount(responsible);
        long storekeeperUnreadBefore = unreadCount(storekeeper);

        action(storekeeper, orderId, "submit")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.submittedAt").value(notNullValue()))
                .andExpect(jsonPath("$.submittedByName").value("Marc Magasinier"))
                .andExpect(jsonPath("$.validatedAt").value(nullValue()))
                .andExpect(jsonPath("$.validatedByName").value(nullValue()))
                .andExpect(jsonPath("$.expectedDeliveryDate").value(nullValue()))
                .andExpect(jsonPath("$.rejectedAt").value(nullValue()))
                .andExpect(jsonPath("$.rejectedByName").value(nullValue()))
                .andExpect(jsonPath("$.rejectionReason").value(nullValue()))
                .andExpect(jsonPath("$.late").value(false))
                .andExpect(jsonPath("$.totalAmount").value(705.0))
                .andExpect(jsonPath("$.approvalRequired").value(true))
                .andExpect(jsonPath("$.approvalThreshold").value(500.0));

        assertThat(unreadCount(responsible)).isEqualTo(responsibleUnreadBefore + 1);
        assertThat(unreadCount(storekeeper)).isEqualTo(storekeeperUnreadBefore);
        assertThat(notificationsOf(storekeeper, orderId)).isEmpty();
        List<Map<String, Object>> requests = notificationsOf(responsible, orderId);
        assertThat(requests).hasSize(1);
        assertThat(requests.getFirst().get("type")).isEqualTo("APPROVAL_REQUESTED");
        assertThat(requests.getFirst().get("productId")).isNull();
        assertThat(requests.getFirst().get("message")).isEqualTo("Bon " + referenceOf(orderId)
                + " de Atelier Fournitures à approuver (705,00" + NBSP + "€), soumis par Marc Magasinier.");
    }

    /** Un bon à approuver n'est plus modifiable ni supprimable : il faut d'abord retirer la demande. */
    @Test
    void pendingOrder_cannotBeModifiedNorDeleted() throws Exception {
        long orderId = submittedOrder();
        long lineId = firstLineId(orderId);
        String expected = "Le bon " + referenceOf(orderId)
                + " a le statut « à approuver » : seul un brouillon peut être modifié ou supprimé";

        addLine(storekeeper, orderId, productIdBySku(storekeeper, "CON-PEI-235"), 1)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(expected));
        mockMvc.perform(put("/api/purchase-orders/%d/lines/%d".formatted(orderId, lineId))
                        .header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\": 100}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(expected));
        mockMvc.perform(delete("/api/purchase-orders/%d/lines/%d".formatted(orderId, lineId))
                        .header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(expected));
        mockMvc.perform(delete("/api/purchase-orders/" + orderId).header(HttpHeaders.AUTHORIZATION, responsible))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(expected));

        detail(storekeeper, orderId)
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.lines[0].quantityOrdered").value(300));
    }

    /** Pas encore envoyé au fournisseur : ni PDF, ni nouvelle soumission, ni validation, ni annulation, ni réception. */
    @Test
    void pendingOrder_cannotBeExportedSubmittedValidatedCancelledNorReceived() throws Exception {
        long orderId = submittedOrder();
        String reference = referenceOf(orderId);

        mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, responsible))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + reference + " a le statut « à approuver » : "
                        + "seul un bon validé, partiellement reçu, reçu ou soldé peut être exporté en PDF"));
        action(storekeeper, orderId, "submit")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + reference
                        + " a le statut « à approuver » : seul un brouillon peut être soumis à approbation"));
        action(responsible, orderId, "validate")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + reference
                        + " a le statut « à approuver » : seul un brouillon peut être validé"));
        action(responsible, orderId, "cancel").andExpect(status().isConflict());
        mockMvc.perform(post("/api/purchase-orders/%d/receptions".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lines\": [{\"lineId\": %d, \"quantity\": 1}]}".formatted(firstLineId(orderId))))
                .andExpect(status().isConflict());
    }

    /** Un bon à approuver n'a pas été envoyé : ni attendu, ni « déjà en commande », ni en retard. */
    @Test
    void pendingOrder_isNeitherAwaitingDeliveryNorOnOrderNorLate() throws Exception {
        long mdfId = productIdBySku(storekeeper, "CON-MDF-3MM");
        long onOrderBefore = purchaseOrderService.quantityOnOrder(mdfId);

        long orderId = submittedOrder();

        assertThat(purchaseOrderService.quantityOnOrder(mdfId)).isEqualTo(onOrderBefore);
        assertThat(purchaseOrderService.findAwaitingDelivery())
                .extracting(order -> order.id()).doesNotContain(orderId);
        detail(storekeeper, orderId).andExpect(jsonPath("$.late").value(false));
    }

    // ---------- Retrait ----------

    @Test
    void withdraw_returnsToDraft_marksTheRequestRead_withoutNewNotification() throws Exception {
        long responsibleUnreadBefore = unreadCount(responsible);
        long storekeeperUnreadBefore = unreadCount(storekeeper);
        long orderId = submittedOrder();
        assertThat(unreadCount(responsible)).isEqualTo(responsibleUnreadBefore + 1);

        action(storekeeper, orderId, "withdraw")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                // Historique conservé
                .andExpect(jsonPath("$.submittedAt").value(notNullValue()))
                .andExpect(jsonPath("$.submittedByName").value("Marc Magasinier"))
                .andExpect(jsonPath("$.rejectionReason").value(nullValue()));

        assertThat(unreadCount(responsible)).isEqualTo(responsibleUnreadBefore);
        assertThat(unreadCount(storekeeper)).isEqualTo(storekeeperUnreadBefore);
        assertThat(notificationsOf(storekeeper, orderId)).isEmpty();
        // De nouveau modifiable
        mockMvc.perform(put("/api/purchase-orders/%d/lines/%d".formatted(orderId, firstLineId(orderId)))
                        .header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\": 100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(235.0));
    }

    /** Retirer est ouvert aux deux rôles côté serveur. */
    @Test
    void withdraw_byResponsible_isAllowed() throws Exception {
        long orderId = submittedOrder();

        action(responsible, orderId, "withdraw")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void withdraw_draft_returns409() throws Exception {
        long orderId = draftWithMdf(storekeeper, 300);

        action(storekeeper, orderId, "withdraw")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId) + " a le statut « brouillon » : "
                        + "seule une demande d'approbation en attente peut être retirée"));
    }

    // ---------- Approbation ----------

    @Test
    void approve_validatesTheOrder_marksTheRequestRead_andNotifiesOnlyStorekeepers() throws Exception {
        long responsibleUnreadBefore = unreadCount(responsible);
        long orderId = submittedOrder();
        long storekeeperUnreadBefore = unreadCount(storekeeper);

        action(responsible, orderId, "approve")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.validatedByName").value("Rita Responsable"))
                .andExpect(jsonPath("$.validatedAt").value(notNullValue()))
                .andExpect(jsonPath("$.expectedDeliveryDate").value(today().plusDays(6).toString()))
                .andExpect(jsonPath("$.submittedByName").value("Marc Magasinier"))
                .andExpect(jsonPath("$.late").value(false));

        // La demande traitée n'est plus « non lue » pour le responsable
        assertThat(unreadCount(responsible)).isEqualTo(responsibleUnreadBefore);
        assertThat(unreadCount(storekeeper)).isEqualTo(storekeeperUnreadBefore + 1);
        List<Map<String, Object>> decisions = notificationsOf(storekeeper, orderId);
        assertThat(decisions).hasSize(1);
        assertThat(decisions.getFirst().get("type")).isEqualTo("ORDER_APPROVED");
        assertThat(decisions.getFirst().get("message")).isEqualTo("Bon " + referenceOf(orderId)
                + " de Atelier Fournitures approuvé par Rita Responsable : il peut être envoyé au fournisseur.");
        assertThat(notificationsOf(responsible, orderId)).extracting(notification -> notification.get("type"))
                .containsExactly("APPROVAL_REQUESTED");
        // Bon approuvé : désormais attendu, exportable et annulable par le responsable
        mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(orderId)).header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk());
        action(responsible, orderId, "cancel")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void approve_draft_returns409() throws Exception {
        long orderId = draftWithMdf(storekeeper, 300);

        action(responsible, orderId, "approve")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId)
                        + " a le statut « brouillon » : seul un bon à approuver peut être approuvé"));
    }

    @Test
    void approve_twice_returns409TheSecondTime() throws Exception {
        long orderId = submittedOrder();
        action(responsible, orderId, "approve").andExpect(status().isOk());

        action(responsible, orderId, "approve")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId)
                        + " a le statut « validé » : seul un bon à approuver peut être approuvé"));
    }

    // ---------- Refus ----------

    @Test
    void reject_withoutReason_returns400() throws Exception {
        long orderId = submittedOrder();

        reject(responsible, orderId, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Données invalides"))
                .andExpect(jsonPath("$.fieldErrors.reason").value("Le motif du refus est obligatoire"));
    }

    @Test
    void reject_withBlankReason_returns400() throws Exception {
        long orderId = submittedOrder();

        reject(responsible, orderId, "{\"reason\": \"   \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reason").value("Le motif du refus est obligatoire"));
    }

    @Test
    void reject_withReasonOf501Characters_returns400() throws Exception {
        long orderId = submittedOrder();

        reject(responsible, orderId, reasonJson("x".repeat(501)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reason").value("Le motif ne peut pas dépasser 500 caractères"));
        detail(responsible, orderId).andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));
    }

    @Test
    void reject_withoutBody_returns400() throws Exception {
        long orderId = submittedOrder();

        reject(responsible, orderId, "").andExpect(status().isBadRequest());
    }

    @Test
    void reject_withReasonOfExactly500Characters_isAccepted() throws Exception {
        long orderId = submittedOrder();
        String reason = "x".repeat(500);

        reject(responsible, orderId, reasonJson(reason))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rejectionReason").value(reason));
    }

    /** Refus : brouillon avec le motif nettoyé, visible dans le détail ; la décision va aux seuls magasiniers. */
    @Test
    void reject_returnsToDraftWithTheReason_andNotifiesOnlyStorekeepers() throws Exception {
        long responsibleUnreadBefore = unreadCount(responsible);
        long orderId = submittedOrder();
        long storekeeperUnreadBefore = unreadCount(storekeeper);

        reject(responsible, orderId, reasonJson("  150 panneaux, c'est trop : le projet n'en demande que 100.  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.rejectionReason").value("150 panneaux, c'est trop : le projet n'en demande que 100."))
                .andExpect(jsonPath("$.rejectedByName").value("Rita Responsable"))
                .andExpect(jsonPath("$.rejectedAt").value(notNullValue()))
                .andExpect(jsonPath("$.submittedByName").value("Marc Magasinier"))
                .andExpect(jsonPath("$.validatedAt").value(nullValue()));

        // Le motif reste visible par le magasinier dans le détail du bon
        detail(storekeeper, orderId)
                .andExpect(jsonPath("$.rejectionReason").value("150 panneaux, c'est trop : le projet n'en demande que 100."));
        assertThat(unreadCount(responsible)).isEqualTo(responsibleUnreadBefore);
        assertThat(unreadCount(storekeeper)).isEqualTo(storekeeperUnreadBefore + 1);
        List<Map<String, Object>> decisions = notificationsOf(storekeeper, orderId);
        assertThat(decisions).extracting(notification -> notification.get("type")).containsExactly("ORDER_REJECTED");
        assertThat(decisions.getFirst().get("message")).isEqualTo("Bon " + referenceOf(orderId)
                + " de Atelier Fournitures refusé par Rita Responsable : motif à consulter dans le bon.");
    }

    @Test
    void reject_draft_returns409() throws Exception {
        long orderId = draftWithMdf(storekeeper, 300);

        reject(responsible, orderId, reasonJson("Motif"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId)
                        + " a le statut « brouillon » : seul un bon à approuver peut être refusé"));
    }

    // ---------- Parcours après un refus ----------

    /**
     * Refusé puis ramené sous le seuil : le magasinier le valide lui-même ; le refus reste en trace sur le bon,
     * mais la notification « refusé » est marquée lue (elle n'a plus d'objet) et aucune n'est créée.
     */
    @Test
    void rejectedOrder_correctedUnderTheThreshold_isValidatedByTheStorekeeper() throws Exception {
        long storekeeperUnreadBefore = unreadCount(storekeeper);
        long responsibleUnreadBefore = unreadCount(responsible);
        long orderId = submittedOrder();
        reject(responsible, orderId, reasonJson("Trop de panneaux")).andExpect(status().isOk());
        assertThat(unreadCount(storekeeper)).isEqualTo(storekeeperUnreadBefore + 1);

        mockMvc.perform(put("/api/purchase-orders/%d/lines/%d".formatted(orderId, firstLineId(orderId)))
                        .header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\": 100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalRequired").value(false));
        action(storekeeper, orderId, "validate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.validatedByName").value("Marc Magasinier"))
                .andExpect(jsonPath("$.rejectionReason").value("Trop de panneaux"));

        assertThat(unreadCount(storekeeper)).isEqualTo(storekeeperUnreadBefore);
        assertThat(unreadCount(responsible)).isEqualTo(responsibleUnreadBefore);
        assertThat(notificationsOf(storekeeper, orderId)).singleElement().satisfies(notification -> {
            assertThat(notification.get("type")).isEqualTo("ORDER_REJECTED");
            assertThat(notification.get("read")).isEqualTo(true);
        });
    }

    // ---------- Un seul bon en préparation par fournisseur (création manuelle) ----------

    /** Second bon pour le même fournisseur : refusé, le brouillon existant est cité (pas de découpage sous le seuil). */
    @Test
    void create_secondOrderForASupplierWithADraft_returns409CitingTheDraft() throws Exception {
        long draftId = createDraft(storekeeper);

        createDraftRequest(storekeeper)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le fournisseur Atelier Fournitures a déjà un bon en préparation ("
                        + referenceOf(draftId) + ", brouillon) : complétez-le plutôt que d'en créer un second."));
    }

    /** Le bon à approuver compte aussi : on ne contourne pas l'approbation par un second petit bon. */
    @Test
    void create_secondOrderForASupplierWithAPendingOrder_returns409CitingIt() throws Exception {
        long pendingId = submittedOrder();

        createDraftRequest(responsible)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le fournisseur Atelier Fournitures a déjà un bon en préparation ("
                        + referenceOf(pendingId) + ", à approuver) : attendez la décision du responsable ou retirez "
                        + "la demande pour le compléter, plutôt que d'en créer un second."));
    }

    /** Une fois le bon validé, le fournisseur peut de nouveau recevoir un bon. */
    @Test
    void create_afterTheOrderWasValidated_isAllowedAgain() throws Exception {
        long orderId = draftWithMdf(storekeeper, 100);
        action(storekeeper, orderId, "validate").andExpect(status().isOk());

        createDraftRequest(storekeeper).andExpect(status().isCreated());
    }

    /**
     * Refusé puis soumis de nouveau : le refus non lu est marqué lu (le magasinier a corrigé), une NOUVELLE
     * demande est créée (l'ancienne, lue, ne bloque pas l'anti-doublon), puis l'approbation valide le bon.
     */
    @Test
    void rejectedOrder_resubmittedThenApproved_replacesTheNotifications() throws Exception {
        long responsibleUnreadBefore = unreadCount(responsible);
        long storekeeperUnreadBefore = unreadCount(storekeeper);
        long orderId = submittedOrder();
        reject(responsible, orderId, reasonJson("Vérifier le prix")).andExpect(status().isOk());
        assertThat(unreadCount(storekeeper)).isEqualTo(storekeeperUnreadBefore + 1);

        action(storekeeper, orderId, "submit")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                // Le refus précédent reste affiché au responsable
                .andExpect(jsonPath("$.rejectionReason").value("Vérifier le prix"));

        assertThat(unreadCount(storekeeper)).isEqualTo(storekeeperUnreadBefore);
        assertThat(unreadCount(responsible)).isEqualTo(responsibleUnreadBefore + 1);
        assertThat(notificationsOf(responsible, orderId))
                .filteredOn(notification -> "APPROVAL_REQUESTED".equals(notification.get("type")))
                .hasSize(2);

        action(responsible, orderId, "approve")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.validatedByName").value("Rita Responsable"))
                .andExpect(jsonPath("$.rejectionReason").value("Vérifier le prix"));
        assertThat(unreadCount(responsible)).isEqualTo(responsibleUnreadBefore);
    }

    // ---------- Liste ----------

    @Test
    void listFilter_pendingApproval_returnsOnlyPendingOrdersWithTheirSubmissionDate() throws Exception {
        long orderId = submittedOrder();

        mockMvc.perform(get("/api/purchase-orders").param("status", "PENDING_APPROVAL").param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(hasItem((int) orderId)))
                .andExpect(jsonPath("$.content[*].status").value(everyItem(is("PENDING_APPROVAL"))))
                .andExpect(jsonPath("$.content[*].submittedAt").value(everyItem(notNullValue())))
                .andExpect(jsonPath("$.content[?(@.id == %d)].totalAmount".formatted(orderId)).value(hasItem(705.0)));
    }

    /** Un brouillon jamais soumis a submittedAt null dans la liste ; il n'apparaît pas dans le filtre. */
    @Test
    void listSummary_ofANeverSubmittedDraft_hasNoSubmissionDate() throws Exception {
        long orderId = draftWithMdf(storekeeper, 300);

        mockMvc.perform(get("/api/purchase-orders").param("status", "DRAFT").param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == %d)].submittedAt".formatted(orderId)).value(hasItem(nullValue())));
        mockMvc.perform(get("/api/purchase-orders").param("status", "PENDING_APPROVAL").param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(jsonPath("$.content[*].id").value(not(hasItem((int) orderId))));
    }

    // ---------- Outils ----------

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    /** Bon de 705,00 € (300 panneaux MDF) soumis par le magasinier. */
    private long submittedOrder() throws Exception {
        long orderId = draftWithMdf(storekeeper, 300);
        action(storekeeper, orderId, "submit").andExpect(status().isOk());
        return orderId;
    }

    /** Brouillon d'Atelier Fournitures avec une ligne de panneaux MDF à 2,35 €. */
    private long draftWithMdf(String bearer, int quantity) throws Exception {
        long orderId = createDraft(bearer);
        addLine(bearer, orderId, productIdBySku(bearer, "CON-MDF-3MM"), quantity).andExpect(status().isCreated());
        return orderId;
    }

    /** 10 plateaux PEI à 29,00 € + 175 forets à 1,20 € = 500,00 € pile. */
    private long orderOfExactly500Euros() throws Exception {
        long orderId = createDraft(storekeeper);
        addLine(storekeeper, orderId, productIdBySku(storekeeper, "CON-PEI-235"), 10).andExpect(status().isCreated());
        addLine(storekeeper, orderId, productIdBySku(storekeeper, "OUT-FORET-3"), 175).andExpect(status().isCreated());
        return orderId;
    }

    private long createDraft(String bearer) throws Exception {
        String body = createDraftRequest(bearer)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    /** Création manuelle d'un bon pour Atelier Fournitures (aucun bon en préparation dans le seed). */
    private ResultActions createDraftRequest(String bearer) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"supplierId\": %d}".formatted(supplierIdByName(bearer, "Atelier Fournitures"))));
    }

    private ResultActions addLine(String bearer, long orderId, long productId, int quantity) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/lines".formatted(orderId))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\": %d, \"quantity\": %d}".formatted(productId, quantity)));
    }

    private ResultActions action(String bearer, long orderId, String action) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/%s".formatted(orderId, action))
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private ResultActions reject(String bearer, long orderId, String json) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/reject".formatted(orderId))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private ResultActions detail(String bearer, long orderId) throws Exception {
        return mockMvc.perform(get("/api/purchase-orders/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
    }

    private String referenceOf(long orderId) throws Exception {
        return JsonPath.read(detail(storekeeper, orderId).andReturn().getResponse().getContentAsString(), "$.reference");
    }

    private long firstLineId(long orderId) throws Exception {
        String body = detail(storekeeper, orderId).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.lines[0].id")).longValue();
    }

    private static String reasonJson(String reason) {
        return "{\"reason\": \"%s\"}".formatted(reason);
    }

    private long unreadCount(String bearer) throws Exception {
        // Les mises à jour en masse (marquage automatique) contournent le cache de la session : on repart de la base
        entityManager.flush();
        entityManager.clear();
        String body = mockMvc.perform(get("/api/notifications/unread-count").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.count")).longValue();
    }

    /** Notifications d'un bon visibles par le rôle connecté (une page de 100 suffit dans ces tests). */
    private List<Map<String, Object>> notificationsOf(String bearer, long orderId) throws Exception {
        entityManager.flush();
        entityManager.clear();
        String body = mockMvc.perform(get("/api/notifications").param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> notifications = JsonPath.read(body, "$.content");
        return notifications.stream()
                .filter(notification -> notification.get("purchaseOrderId") != null
                        && ((Number) notification.get("purchaseOrderId")).longValue() == orderId)
                .toList();
    }
}
