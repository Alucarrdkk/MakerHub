package be.makerhub.order;

import static be.makerhub.order.OrderTestData.APPROVAL_THRESHOLD;
import static be.makerhub.order.OrderTestData.AUTHOR;
import static be.makerhub.order.OrderTestData.NOW;
import static be.makerhub.order.OrderTestData.RESPONSIBLE;
import static be.makerhub.order.OrderTestData.addLine;
import static be.makerhub.order.OrderTestData.draft;
import static be.makerhub.order.OrderTestData.product;
import static be.makerhub.order.OrderTestData.supplier;
import static be.makerhub.order.OrderTestData.ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ForbiddenActionException;
import be.makerhub.common.InvalidRequestException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.notification.NotificationService;
import be.makerhub.notification.NotificationType;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.product.Product;
import be.makerhub.settings.AppSettingsService;
import be.makerhub.settings.SettingsTestData;
import be.makerhub.supplier.Supplier;
import be.makerhub.user.UserService;

/**
 * Tests unitaires de PurchaseOrderApprovalService : chaque action charge le bon VERROUILLÉ (getOrderForUpdate),
 * construit le DTO APRÈS la modification de l'entité et AVANT les notifications, puis gère les notifications du
 * circuit (marquage automatique « lue » et création). Services simulés ; horloge FIXE au 10/11/2026.
 *
 * Bon n° 5 d'Atelier Fournitures (délai 6 jours) : 300 panneaux MDF à 2,35 € = 705,00 € (au-delà du seuil de
 * 500,00 €) ou 100 panneaux = 235,00 € (sous le seuil).
 */
@ExtendWith(MockitoExtension.class)
class PurchaseOrderApprovalServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    private static final long ORDER_ID = 5L;

    @Mock
    private PurchaseOrderService purchaseOrderService;

    @Mock
    private UserService userService;

    @Mock
    private NotificationService notificationService;

    @Mock
    private AppSettingsService appSettingsService;

    private PurchaseOrderApprovalService approvalService;

    private final Supplier supplier = supplier(1L, "Atelier Fournitures", 6);
    private final Product mdf = product(10L, "Panneau MDF", supplier, 40, 15, 10, "2.35");

    @BeforeEach
    void setUp() {
        approvalService = new PurchaseOrderApprovalService(purchaseOrderService, userService, notificationService,
                appSettingsService, Clock.fixed(NOW, ZoneOffset.UTC));
        // lenient : le retrait ne lit aucun utilisateur, et une action refusée ne lit pas toujours le seuil
        lenient().when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);
        lenient().when(userService.getByUsername("responsable")).thenReturn(RESPONSIBLE);
        lenient().when(appSettingsService.current()).thenReturn(SettingsTestData.DEFAULT_SETTINGS);
    }

    // ---------- Validation directe ----------

    @Test
    void validate_locksTheOrderAndRecordsValidatorAndDelivery_withoutCreatingANotification() {
        PurchaseOrder order = givenLockedOrder(orderWith(100));

        PurchaseOrderDetail detail = approvalService.validate(ORDER_ID, "magasinier");

        InOrder calls = inOrder(purchaseOrderService);
        calls.verify(purchaseOrderService).getOrderForUpdate(ORDER_ID);
        calls.verify(purchaseOrderService).toDetail(order);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        assertThat(order.getValidatedBy()).isSameAs(AUTHOR);
        assertThat(order.getValidatedAt()).isEqualTo(NOW);
        // Aujourd'hui + délai des produits du bon (6 jours, celui du fournisseur)
        assertThat(order.getExpectedDeliveryDate()).isEqualTo(TODAY.plusDays(6));
        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        // La personne a agi elle-même : personne à prévenir. Un refus précédent non lu n'a plus d'objet (bon
        // corrigé puis validé) : il est marqué lu, APRÈS la construction de la réponse
        InOrder afterDetail = inOrder(purchaseOrderService, notificationService);
        afterDetail.verify(purchaseOrderService).toDetail(order);
        afterDetail.verify(notificationService).markOrderNotificationsAsRead(ORDER_ID, NotificationType.ORDER_REJECTED);
        verifyNoMoreInteractions(notificationService);
    }

    /**
     * Deux produits du même fournisseur (délai habituel 6 jours) avec leurs propres délais, 3 et 8 jours :
     * le bon arrive en une fois, la livraison prévue suit donc le plus long.
     */
    @Test
    void validate_expectsDeliveryAfterTheLongestLeadTimeOfTheLines() {
        PurchaseOrder order = draft(ORDER_ID, supplier);
        addLine(order, 1L, product(11L, "Colle", supplier, 5, 2, 1, "4.00", 3), 1, null);
        addLine(order, 2L, product(12L, "Plaque", supplier, 5, 2, 1, "9.00", 8), 1, null);
        givenLockedOrder(order);

        PurchaseOrderDetail detail = approvalService.validate(ORDER_ID, "magasinier");

        assertThat(order.getExpectedDeliveryDate()).isEqualTo(TODAY.plusDays(8));
        assertThat(detail.leadTimeDays()).isEqualTo(8);
    }

    /**
     * Le délai affiché d'un bon validé se déduit des dates figées : changer ensuite le délai d'un produit ne
     * modifie ni la livraison prévue, ni le délai du bon, qui restent cohérents entre eux.
     */
    @Test
    void validatedOrder_keepsItsLeadTimeWhenAProductLeadTimeChangesAfterwards() {
        Product slow = product(12L, "Plaque", supplier, 5, 2, 1, "9.00", 8);
        PurchaseOrder order = draft(ORDER_ID, supplier);
        addLine(order, 1L, slow, 1, null);
        givenLockedOrder(order);
        approvalService.validate(ORDER_ID, "magasinier");

        slow.setLeadTimeDays(20);

        assertThat(order.getExpectedDeliveryDate()).isEqualTo(TODAY.plusDays(8));
        assertThat(order.leadTimeDays(ZONE)).isEqualTo(8);
        assertThat(PurchaseOrderMapper.toDetail(order, TODAY, ZONE, APPROVAL_THRESHOLD).leadTimeDays()).isEqualTo(8);
    }

    /**
     * Le jour de validation se compte dans le fuseau de l'atelier, à la création comme à la relecture du délai.
     * À 23 h 30 UTC le 10/11, il est déjà 0 h 30 le 11/11 à Bruxelles : la livraison prévue part du 11/11 et le
     * délai déduit des deux dates vaut exactement 8 jours (compté en UTC, il en afficherait 9).
     */
    @Test
    void validate_lateInTheEveningUtc_countsTheValidationDayInTheWorkshopTimeZone() {
        ZoneId brussels = ZoneId.of("Europe/Brussels");
        Instant lateEveningUtc = Instant.parse("2026-11-10T23:30:00Z");
        PurchaseOrderApprovalService brusselsService = new PurchaseOrderApprovalService(purchaseOrderService,
                userService, notificationService, appSettingsService, Clock.fixed(lateEveningUtc, brussels));
        PurchaseOrder order = draft(ORDER_ID, supplier);
        addLine(order, 1L, product(11L, "Colle", supplier, 5, 2, 1, "4.00", 3), 1, null);
        addLine(order, 2L, product(12L, "Plaque", supplier, 5, 2, 1, "9.00", 8), 1, null);
        givenLockedOrder(order);

        brusselsService.validate(ORDER_ID, "magasinier");

        LocalDate brusselsToday = LocalDate.of(2026, 11, 11);
        assertThat(LocalDate.ofInstant(lateEveningUtc, brussels)).isEqualTo(brusselsToday);
        assertThat(order.getExpectedDeliveryDate()).isEqualTo(brusselsToday.plusDays(8));
        assertThat(order.leadTimeDays(brussels)).isEqualTo(8);
    }

    @Test
    void validate_aboveTheThresholdByStorekeeper_isForbiddenAndBuildsNothing() {
        PurchaseOrder order = givenLockedOrder(orderWith(300));

        assertThatThrownBy(() -> approvalService.validate(ORDER_ID, "magasinier"))
                .isInstanceOf(ForbiddenActionException.class);

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
        verify(purchaseOrderService, never()).toDetail(any());
        verifyNoInteractions(notificationService);
    }

    @Test
    void validate_aboveTheThresholdByResponsible_isAllowed() {
        PurchaseOrder order = givenLockedOrder(orderWith(300));

        approvalService.validate(ORDER_ID, "responsable");

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        assertThat(order.getValidatedBy()).isSameAs(RESPONSIBLE);
        verify(notificationService).markOrderNotificationsAsRead(ORDER_ID, NotificationType.ORDER_REJECTED);
        verifyNoMoreInteractions(notificationService);
    }

    /** Le seuil vient des paramètres de gestion, relus à chaque action, jamais d'une constante du circuit. */
    @Test
    void validate_usesTheThresholdOfTheCurrentSettings() {
        when(appSettingsService.current()).thenReturn(SettingsTestData.withApprovalThreshold("1000.00"));
        PurchaseOrder order = givenLockedOrder(orderWith(300));

        approvalService.validate(ORDER_ID, "magasinier");

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
    }

    // ---------- Soumission ----------

    /** Ordre voulu : verrou, entité, DTO, refus précédent marqué lu, puis demande aux responsables. */
    @Test
    void submit_locksBuildsTheDetailThenMarksRejectionsReadAndNotifiesResponsibles() {
        PurchaseOrder order = givenLockedOrder(orderWith(300));

        PurchaseOrderDetail detail = approvalService.submit(ORDER_ID, "magasinier");

        InOrder calls = inOrder(purchaseOrderService, notificationService);
        calls.verify(purchaseOrderService).getOrderForUpdate(ORDER_ID);
        calls.verify(purchaseOrderService).toDetail(order);
        calls.verify(notificationService).markOrderNotificationsAsRead(ORDER_ID, NotificationType.ORDER_REJECTED);
        calls.verify(notificationService).notifyApprovalRequested(detail);
        verifyNoMoreInteractions(notificationService);
        // Le DTO transmis à la notification décrit le bon tel qu'il vient d'être soumis
        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.PENDING_APPROVAL);
        assertThat(detail.submittedByName()).isEqualTo("Marc Magasinier");
        assertThat(detail.submittedAt()).isEqualTo(NOW);
    }

    @Test
    void submit_underTheThreshold_isRefusedWithoutNotification() {
        PurchaseOrder order = givenLockedOrder(orderWith(100));

        assertThatThrownBy(() -> approvalService.submit(ORDER_ID, "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageEndingWith(": validez-le directement.");

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
        verifyNoInteractions(notificationService);
    }

    // ---------- Approbation ----------

    @Test
    void approve_validatesThenMarksTheRequestReadAndNotifiesStorekeepers() {
        PurchaseOrder order = givenLockedOrder(submitted(orderWith(300)));

        PurchaseOrderDetail detail = approvalService.approve(ORDER_ID, "responsable");

        InOrder calls = inOrder(purchaseOrderService, notificationService);
        calls.verify(purchaseOrderService).getOrderForUpdate(ORDER_ID);
        calls.verify(purchaseOrderService).toDetail(order);
        calls.verify(notificationService).markOrderNotificationsAsRead(ORDER_ID, NotificationType.APPROVAL_REQUESTED);
        calls.verify(notificationService).notifyOrderApproved(detail);
        verifyNoMoreInteractions(notificationService);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        assertThat(order.getValidatedBy()).isSameAs(RESPONSIBLE);
        assertThat(order.getExpectedDeliveryDate()).isEqualTo(TODAY.plusDays(6));
        assertThat(detail.validatedByName()).isEqualTo("Rita Responsable");
    }

    /** L'approbation suit la même règle que la validation : délai le plus long des lignes, compté au jour de l'approbation. */
    @Test
    void approve_expectsDeliveryAfterTheLongestLeadTimeOfTheLines() {
        PurchaseOrder order = orderWith(300);
        addLine(order, 2L, product(12L, "Plaque", supplier, 5, 2, 1, "9.00", 8), 1, null);
        givenLockedOrder(submitted(order));

        PurchaseOrderDetail detail = approvalService.approve(ORDER_ID, "responsable");

        // MDF au délai habituel (6 jours), plaque à 8 jours
        assertThat(order.getExpectedDeliveryDate()).isEqualTo(TODAY.plusDays(8));
        assertThat(detail.leadTimeDays()).isEqualTo(8);
    }

    @Test
    void approve_draft_isRefusedWithoutNotification() {
        givenLockedOrder(orderWith(300));

        assertThatThrownBy(() -> approvalService.approve(ORDER_ID, "responsable"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « brouillon » : seul un bon à approuver peut être approuvé");

        verifyNoInteractions(notificationService);
    }

    // ---------- Refus ----------

    /** Le motif est enregistré sans les espaces de début et de fin (strip, espaces Unicode compris). */
    @Test
    void reject_stripsTheReasonThenMarksTheRequestReadAndNotifiesStorekeepers() {
        PurchaseOrder order = givenLockedOrder(submitted(orderWith(300)));

        PurchaseOrderDetail detail = approvalService.reject(ORDER_ID, "responsable", "   Trop de panneaux \n");

        InOrder calls = inOrder(purchaseOrderService, notificationService);
        calls.verify(purchaseOrderService).getOrderForUpdate(ORDER_ID);
        calls.verify(purchaseOrderService).toDetail(order);
        calls.verify(notificationService).markOrderNotificationsAsRead(ORDER_ID, NotificationType.APPROVAL_REQUESTED);
        calls.verify(notificationService).notifyOrderRejected(detail);
        verifyNoMoreInteractions(notificationService);
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
        assertThat(order.getRejectionReason()).isEqualTo("Trop de panneaux");
        assertThat(order.getRejectedBy()).isSameAs(RESPONSIBLE);
        assertThat(order.getRejectedAt()).isEqualTo(NOW);
        assertThat(detail.rejectedByName()).isEqualTo("Rita Responsable");
    }

    @Test
    void reject_withBlankReason_isAnInvalidRequestWithoutNotification() {
        PurchaseOrder order = givenLockedOrder(submitted(orderWith(300)));

        assertThatThrownBy(() -> approvalService.reject(ORDER_ID, "responsable", "  \t "))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Le motif du refus est obligatoire");

        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.PENDING_APPROVAL);
        verifyNoInteractions(notificationService);
    }

    @Test
    void reject_withNullReason_isAnInvalidRequest() {
        givenLockedOrder(submitted(orderWith(300)));

        assertThatThrownBy(() -> approvalService.reject(ORDER_ID, "responsable", null))
                .isInstanceOf(InvalidRequestException.class);

        verifyNoInteractions(notificationService);
    }

    // ---------- Retrait ----------

    /** La demande n'a plus d'objet : marquée lue ; aucune nouvelle notification, aucun utilisateur lu. */
    @Test
    void withdraw_returnsToDraftAndMarksTheRequestRead_withoutNewNotification() {
        PurchaseOrder order = givenLockedOrder(submitted(orderWith(300)));

        PurchaseOrderDetail detail = approvalService.withdraw(ORDER_ID);

        InOrder calls = inOrder(purchaseOrderService, notificationService);
        calls.verify(purchaseOrderService).getOrderForUpdate(ORDER_ID);
        calls.verify(purchaseOrderService).toDetail(order);
        calls.verify(notificationService).markOrderNotificationsAsRead(ORDER_ID, NotificationType.APPROVAL_REQUESTED);
        verifyNoMoreInteractions(notificationService);
        verifyNoInteractions(userService);
        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.DRAFT);
        // Historique conservé
        assertThat(detail.submittedAt()).isEqualTo(NOW);
    }

    @Test
    void withdraw_draft_isRefusedWithoutTouchingNotifications() {
        givenLockedOrder(orderWith(300));

        assertThatThrownBy(() -> approvalService.withdraw(ORDER_ID))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « brouillon » : seule une demande d'approbation en "
                        + "attente peut être retirée");

        verifyNoInteractions(notificationService);
    }

    // ---------- Bon introuvable ----------

    @Test
    void everyAction_onUnknownOrder_propagatesNotFoundWithoutTouchingNotifications() {
        when(purchaseOrderService.getOrderForUpdate(anyLong()))
                .thenThrow(new ResourceNotFoundException("Bon de commande introuvable (id 99)"));

        assertThatThrownBy(() -> approvalService.validate(99L, "magasinier")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> approvalService.submit(99L, "magasinier")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> approvalService.approve(99L, "responsable")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> approvalService.reject(99L, "responsable", "Motif"))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> approvalService.withdraw(99L)).isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(notificationService);
        verify(purchaseOrderService, never()).toDetail(any());
    }

    // ---------- Données ----------

    /** Brouillon n° 5 avec une ligne de panneaux MDF. */
    private PurchaseOrder orderWith(int mdfQuantity) {
        PurchaseOrder order = draft(ORDER_ID, supplier);
        addLine(order, 1L, mdf, mdfQuantity, null);
        return order;
    }

    private static PurchaseOrder submitted(PurchaseOrder order) {
        order.submitForApproval(AUTHOR, NOW, APPROVAL_THRESHOLD);
        return order;
    }

    /**
     * Le bon renvoyé par getOrderForUpdate ; le DTO est construit par le vrai mapper au moment de l'appel
     * (lenient : une action refusée n'en construit pas), il reflète donc l'état de l'entité à cet instant.
     */
    private PurchaseOrder givenLockedOrder(PurchaseOrder order) {
        when(purchaseOrderService.getOrderForUpdate(ORDER_ID)).thenReturn(order);
        lenient().when(purchaseOrderService.toDetail(order))
                .thenAnswer(invocation -> PurchaseOrderMapper.toDetail(order, TODAY, ZONE, APPROVAL_THRESHOLD));
        return order;
    }
}
