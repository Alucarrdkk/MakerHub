package be.makerhub.order;

import static be.makerhub.order.OrderTestData.APPROVAL_THRESHOLD;
import static be.makerhub.order.OrderTestData.AUTHOR;
import static be.makerhub.order.OrderTestData.NOW;
import static be.makerhub.order.OrderTestData.addLine;
import static be.makerhub.order.OrderTestData.draft;
import static be.makerhub.order.OrderTestData.product;
import static be.makerhub.order.OrderTestData.supplier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.notification.NotificationService;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.Product;
import be.makerhub.product.ProductService;
import be.makerhub.supplier.Supplier;
import be.makerhub.supplier.SupplierService;
import be.makerhub.user.UserService;

/**
 * Tests unitaires de PurchaseOrderService et des règles portées par l'entité PurchaseOrder :
 * transitions de statut, lignes (fournisseur, doublon, justification), numérotation, seuil d'approbation.
 * La validation passe par le vrai PurchaseOrderApprovalService, branché sur ce PurchaseOrderService : verrou
 * et règles sont ainsi vérifiés de bout en bout. Repositories et services simulés ; horloge FIXE au 10/11/2026.
 */
@ExtendWith(MockitoExtension.class)
class PurchaseOrderServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);

    // Délai de livraison de 6 jours
    private final Supplier supplier = supplier(1L, "Atelier Fournitures", 6);
    private final Supplier otherSupplier = supplier(2L, "Visserie Express", 2);
    private final Product mdf = product(10L, "Panneau MDF", supplier, 40, 15, 10, "2.35");

    @Mock
    private PurchaseOrderRepository purchaseOrderRepository;

    @Mock
    private PurchaseOrderLineRepository purchaseOrderLineRepository;

    @Mock
    private SupplierService supplierService;

    @Mock
    private ProductService productService;

    @Mock
    private UserService userService;

    @Mock
    private NotificationService notificationService;

    private PurchaseOrderService purchaseOrderService;

    private PurchaseOrderApprovalService purchaseOrderApprovalService;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        purchaseOrderService = new PurchaseOrderService(purchaseOrderRepository, purchaseOrderLineRepository,
                supplierService, productService, userService, clock, APPROVAL_THRESHOLD);
        purchaseOrderApprovalService = new PurchaseOrderApprovalService(purchaseOrderService, userService,
                notificationService, clock);
        // lenient : seules la création et la validation lisent l'utilisateur connecté
        lenient().when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);
    }

    // ---------- Création et numérotation ----------

    @Test
    void create_buildsEmptyDraftNumberedWithYearAndSequence() {
        when(supplierService.getSupplier(1L)).thenReturn(supplier);
        when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);
        when(purchaseOrderRepository.nextReferenceNumber()).thenReturn(42L);
        when(purchaseOrderRepository.save(any(PurchaseOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PurchaseOrderDetail detail = purchaseOrderService.create(1L, "magasinier");

        assertThat(detail.reference()).isEqualTo("BC-2026-0042");
        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.DRAFT);
        assertThat(detail.createdAt()).isEqualTo(NOW);
        assertThat(detail.createdByName()).isEqualTo("Marc Magasinier");
        assertThat(detail.lines()).isEmpty();
        assertThat(detail.totalAmount()).isEqualByComparingTo("0.00");
        assertThat(detail.validatedAt()).isNull();
        assertThat(detail.late()).isFalse();
    }

    /** Même verrou que la génération, pris AVANT de chercher un bon en préparation (double clic, génération). */
    @Test
    void create_takesTheDraftCreationLockBeforeLookingForAnOrderInPreparation() {
        when(supplierService.getSupplier(1L)).thenReturn(supplier);
        when(purchaseOrderRepository.save(any(PurchaseOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        purchaseOrderService.create(1L, "magasinier");

        InOrder calls = inOrder(purchaseOrderRepository);
        calls.verify(purchaseOrderRepository).acquireTransactionLock(OrderProposalService.PROPOSAL_LOCK_KEY);
        calls.verify(purchaseOrderRepository).findBySupplierIdAndStatusInOrderByCreatedAtDescIdDesc(
                1L, PurchaseOrderStatus.IN_PREPARATION);
        calls.verify(purchaseOrderRepository).save(any(PurchaseOrder.class));
    }

    /** Un brouillon ET un bon à approuver (cas laissé par la génération) : c'est le brouillon qui est cité. */
    @Test
    void create_forASupplierWithAnOrderInPreparation_isRefusedAndCitesTheDraftFirst() {
        PurchaseOrder pending = draft(7L, supplier);
        addLine(pending, 1L, mdf, 300, null);
        pending.submitForApproval(AUTHOR, NOW, APPROVAL_THRESHOLD);
        PurchaseOrder existingDraft = draft(6L, supplier);
        when(supplierService.getSupplier(1L)).thenReturn(supplier);
        when(purchaseOrderRepository.findBySupplierIdAndStatusInOrderByCreatedAtDescIdDesc(
                1L, PurchaseOrderStatus.IN_PREPARATION)).thenReturn(List.of(pending, existingDraft));

        assertThatThrownBy(() -> purchaseOrderService.create(1L, "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le fournisseur Atelier Fournitures a déjà un bon en préparation (BC-2026-0006, brouillon) : "
                        + "complétez-le plutôt que d'en créer un second.");
        verify(purchaseOrderRepository, never()).save(any());
        verify(purchaseOrderRepository, never()).nextReferenceNumber();
    }

    @Test
    void create_forASupplierWithOnlyAPendingOrder_isRefusedAndCitesIt() {
        PurchaseOrder pending = draft(7L, supplier);
        addLine(pending, 1L, mdf, 300, null);
        pending.submitForApproval(AUTHOR, NOW, APPROVAL_THRESHOLD);
        when(supplierService.getSupplier(1L)).thenReturn(supplier);
        when(purchaseOrderRepository.findBySupplierIdAndStatusInOrderByCreatedAtDescIdDesc(
                1L, PurchaseOrderStatus.IN_PREPARATION)).thenReturn(List.of(pending));

        assertThatThrownBy(() -> purchaseOrderService.create(1L, "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le fournisseur Atelier Fournitures a déjà un bon en préparation (BC-2026-0007, à approuver) : "
                        + "attendez la décision du responsable ou retirez la demande pour le compléter, plutôt que "
                        + "d'en créer un second.");
        verify(purchaseOrderRepository, never()).save(any());
    }

    @Test
    void findById_withUnknownOrder_throwsResourceNotFoundException() {
        when(purchaseOrderRepository.findDetailById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> purchaseOrderService.findById(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Bon de commande introuvable (id 99)");
    }

    // ---------- Lignes ----------

    @Test
    void addLine_usesCurrentProductPriceAndNoJustification() {
        PurchaseOrder order = givenOrder(draft(5L, supplier));
        when(productService.getProduct(10L)).thenReturn(mdf);

        PurchaseOrderDetail detail = purchaseOrderService.addLine(5L, 10L, 20);

        assertThat(detail.lines()).singleElement().satisfies(line -> {
            assertThat(line.quantityOrdered()).isEqualTo(20);
            assertThat(line.unitPrice()).isEqualByComparingTo("2.35");
            assertThat(line.lineTotal()).isEqualByComparingTo("47.00");
            assertThat(line.justification()).isNull();
        });
        assertThat(detail.totalAmount()).isEqualByComparingTo("47.00");
        // L'INSERT est envoyé tout de suite pour que la ligne ait son id dans la réponse
        verify(purchaseOrderRepository).flush();
        assertThat(order.getLines()).hasSize(1);
    }

    @Test
    void addLine_withProductOfAnotherSupplier_isRefused() {
        givenOrder(draft(5L, supplier));
        Product screw = product(20L, "Vis M4", otherSupplier, 150, 200, 100, "0.11");
        when(productService.getProduct(20L)).thenReturn(screw);

        assertThatThrownBy(() -> purchaseOrderService.addLine(5L, 20L, 100))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le produit « Vis M4 » n'est pas fourni par Atelier Fournitures : il ne peut pas figurer dans ce bon");
    }

    @Test
    void addLine_withProductAlreadyInOrder_isRefused() {
        PurchaseOrder order = givenOrder(draft(5L, supplier));
        addLine(order, 1L, mdf, 10, null);
        when(productService.getProduct(10L)).thenReturn(mdf);

        assertThatThrownBy(() -> purchaseOrderService.addLine(5L, 10L, 5))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le produit « Panneau MDF » figure déjà dans ce bon : modifiez la quantité de sa ligne");
        assertThat(order.getLines()).hasSize(1);
    }

    @Test
    void addLine_onValidatedOrder_isRefused() {
        PurchaseOrder order = givenOrder(validatedOrder());
        when(productService.getProduct(11L)).thenReturn(product(11L, "Alcool", supplier, 3, 3, 6, "9.80"));

        assertThatThrownBy(() -> purchaseOrderService.addLine(5L, 11L, 6))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « validé » : seul un brouillon peut être modifié ou supprimé");
        assertThat(order.getLines()).hasSize(1);
    }

    @Test
    void updateLine_changesQuantityAndKeepsJustification() {
        PurchaseOrder order = givenOrder(draft(5L, supplier));
        addLine(order, 1L, mdf, 10, "Justification d'origine");

        PurchaseOrderDetail detail = purchaseOrderService.updateLine(5L, 1L, 30);

        assertThat(detail.lines().getFirst().quantityOrdered()).isEqualTo(30);
        assertThat(detail.lines().getFirst().justification()).isEqualTo("Justification d'origine");
    }

    @Test
    void updateLine_withUnknownLine_throwsResourceNotFoundException() {
        givenOrder(draft(5L, supplier));

        assertThatThrownBy(() -> purchaseOrderService.updateLine(5L, 99L, 30))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Ligne introuvable (id 99) dans le bon BC-2026-0005");
    }

    @Test
    void removeLine_onValidatedOrder_isRefused() {
        PurchaseOrder order = givenOrder(validatedOrder());

        assertThatThrownBy(() -> purchaseOrderService.removeLine(5L, 1L))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(order.getLines()).hasSize(1);
    }

    @Test
    void removeLine_onDraft_removesTheLine() {
        PurchaseOrder order = givenOrder(draft(5L, supplier));
        addLine(order, 1L, mdf, 10, null);

        PurchaseOrderDetail detail = purchaseOrderService.removeLine(5L, 1L);

        assertThat(detail.lines()).isEmpty();
        assertThat(order.getLines()).isEmpty();
    }

    // ---------- Validation ----------

    @Test
    void validate_draftWithLines_setsValidationDateAndExpectedDelivery() {
        PurchaseOrder order = givenOrder(draft(5L, supplier));
        addLine(order, 1L, mdf, 10, null);

        PurchaseOrderDetail detail = purchaseOrderApprovalService.validate(5L, "magasinier");

        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        assertThat(detail.validatedAt()).isEqualTo(NOW);
        assertThat(detail.validatedByName()).isEqualTo("Marc Magasinier");
        // Aujourd'hui + délai du fournisseur (6 jours)
        assertThat(detail.expectedDeliveryDate()).isEqualTo(TODAY.plusDays(6));
        assertThat(detail.late()).isFalse();
    }

    @Test
    void validate_locksTheOrderBeforeReadingItsStatus() {
        PurchaseOrder order = givenOrder(draft(5L, supplier));
        addLine(order, 1L, mdf, 10, null);

        purchaseOrderApprovalService.validate(5L, "magasinier");

        InOrder calls = inOrder(purchaseOrderRepository);
        calls.verify(purchaseOrderRepository).findByIdForUpdate(5L);
        calls.verify(purchaseOrderRepository).findDetailById(5L);
    }

    @Test
    void writeOnUnknownOrder_throwsResourceNotFoundException() {
        when(purchaseOrderRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> purchaseOrderService.cancel(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Bon de commande introuvable (id 99)");
    }

    @Test
    void validate_whenAProductChangedSupplierSinceItsLine_isRefused() {
        PurchaseOrder order = givenOrder(draft(5L, supplier));
        addLine(order, 1L, mdf, 10, null);
        // Le produit a été rattaché à un autre fournisseur après son ajout au brouillon
        mdf.setSupplier(otherSupplier);

        assertThatThrownBy(() -> purchaseOrderApprovalService.validate(5L, "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le produit « Panneau MDF » n'est pas fourni par Atelier Fournitures : il ne peut pas figurer dans ce bon");
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
    }

    @Test
    void requireExportable_onlyForValidatedOrReceivedOrders() {
        PurchaseOrder order = validatedOrder();
        order.requireExportable();

        assertThatThrownBy(() -> draft(6L, supplier).requireExportable())
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0006 a le statut « brouillon » : seul un bon validé, partiellement reçu, reçu ou soldé peut être exporté en PDF");
        order.cancel();
        assertThatThrownBy(order::requireExportable)
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « annulé »");
        assertThat(PurchaseOrderStatus.EXPORTABLE).containsExactlyInAnyOrder(PurchaseOrderStatus.VALIDATED,
                PurchaseOrderStatus.PARTIALLY_RECEIVED, PurchaseOrderStatus.RECEIVED, PurchaseOrderStatus.CLOSED);
    }

    @Test
    void validate_draftWithoutLine_isRefused() {
        PurchaseOrder order = givenOrder(draft(5L, supplier));

        assertThatThrownBy(() -> purchaseOrderApprovalService.validate(5L, "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 ne contient aucune ligne : il ne peut pas être validé");
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
    }

    @Test
    void validate_alreadyValidatedOrder_isRefused() {
        givenOrder(validatedOrder());

        assertThatThrownBy(() -> purchaseOrderApprovalService.validate(5L, "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « validé » : seul un brouillon peut être validé");
    }

    // ---------- Seuil d'approbation (configuration) ----------

    /** Le seuil est ramené aux centimes : « 500 » s'affiche et se compare comme « 500,00 € ». */
    @Test
    void approvalThreshold_isExposedWithTwoDecimalsAndInTheDetail() {
        PurchaseOrderService service = serviceWithThreshold(new BigDecimal("500"));
        givenOrder(draft(5L, supplier));

        assertThat(service.approvalThreshold()).isEqualTo(new BigDecimal("500.00"));
        PurchaseOrderDetail detail = service.findById(5L);
        assertThat(detail.approvalThreshold()).isEqualTo(new BigDecimal("500.00"));
        assertThat(detail.approvalRequired()).isFalse();
    }

    @Test
    void negativeApprovalThreshold_preventsTheStartWithAClearMessage() {
        assertThatThrownBy(() -> serviceWithThreshold(new BigDecimal("-1")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.orders.approval-threshold")
                .hasMessageContaining("ORDER_APPROVAL_THRESHOLD");
    }

    @Test
    void countPendingApproval_countsOrdersWaitingForApproval() {
        when(purchaseOrderRepository.countByStatus(PurchaseOrderStatus.PENDING_APPROVAL)).thenReturn(3L);

        assertThat(purchaseOrderService.countPendingApproval()).isEqualTo(3);
    }

    // ---------- Annulation ----------

    @Test
    void cancel_validatedOrder_becomesCancelled() {
        givenOrder(validatedOrder());

        assertThat(purchaseOrderService.cancel(5L).status()).isEqualTo(PurchaseOrderStatus.CANCELLED);
    }

    @Test
    void cancel_draft_isRefused() {
        givenOrder(draft(5L, supplier));

        assertThatThrownBy(() -> purchaseOrderService.cancel(5L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « brouillon » : seul un bon validé");
    }

    @Test
    void cancel_alreadyCancelledOrder_isRefused() {
        PurchaseOrder order = givenOrder(validatedOrder());
        order.cancel();

        assertThatThrownBy(() -> purchaseOrderService.cancel(5L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « annulé »");
    }

    // ---------- Suppression et retard ----------

    @Test
    void delete_draft_deletesIt() {
        PurchaseOrder order = givenOrder(draft(5L, supplier));

        purchaseOrderService.delete(5L);

        verify(purchaseOrderRepository).delete(order);
    }

    @Test
    void delete_validatedOrder_isRefused() {
        givenOrder(validatedOrder());

        assertThatThrownBy(() -> purchaseOrderService.delete(5L))
                .isInstanceOf(BusinessRuleException.class);
        verify(purchaseOrderRepository, never()).delete(any());
    }

    @Test
    void isLate_onlyForOrdersAwaitingDeliveryPastTheExpectedDate() {
        PurchaseOrder order = validatedOrder();
        LocalDate expected = order.getExpectedDeliveryDate();

        assertThat(order.isLate(expected)).isFalse();
        assertThat(order.isLate(expected.plusDays(1))).isTrue();
        order.cancel();
        // Un bon annulé n'est plus attendu : jamais en retard
        assertThat(order.isLate(expected.plusDays(1))).isFalse();
        assertThat(draft(6L, supplier).isLate(expected.plusDays(1))).isFalse();
    }

    @Test
    void totalAmount_sumsLinesWithTwoDecimals() {
        PurchaseOrder order = draft(5L, supplier);
        addLine(order, 1L, mdf, 3, null);
        addLine(order, 2L, product(11L, "Alcool", supplier, 3, 3, 6, "9.80"), 6, null);

        // 3 × 2,35 + 6 × 9,80 = 7,05 + 58,80
        assertThat(order.getTotalAmount()).isEqualTo(new BigDecimal("65.85"));
    }

    // ---------- Lectures ajoutées pour l'assistant IA et le rapport hebdomadaire ----------

    @Test
    void findByReference_ignoresCaseAndSurroundingSpacesAndReturnsTheDetail() {
        PurchaseOrder order = validatedOrder();
        when(purchaseOrderRepository.findByReferenceIgnoreCase("bc-2026-0005")).thenReturn(Optional.of(order));
        when(purchaseOrderRepository.findDetailById(5L)).thenReturn(Optional.of(order));

        PurchaseOrderDetail detail = purchaseOrderService.findByReference("  bc-2026-0005 ");

        assertThat(detail.reference()).isEqualTo("BC-2026-0005");
        assertThat(detail.lines()).hasSize(1);
    }

    @Test
    void findByReference_withUnknownReference_throwsResourceNotFoundException() {
        when(purchaseOrderRepository.findByReferenceIgnoreCase("BC-2026-9999")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> purchaseOrderService.findByReference("BC-2026-9999"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Bon de commande introuvable (référence BC-2026-9999)");
    }

    @Test
    void findValidatedBetween_returnsSummariesOfTheOrdersValidatedInThePeriod() {
        Instant from = NOW.minus(7, ChronoUnit.DAYS);
        when(purchaseOrderRepository.findValidatedBetween(from, NOW)).thenReturn(List.of(validatedOrder()));

        List<PurchaseOrderSummary> orders = purchaseOrderService.findValidatedBetween(from, NOW);

        assertThat(orders).singleElement().satisfies(summary -> {
            assertThat(summary.reference()).isEqualTo("BC-2026-0005");
            assertThat(summary.status()).isEqualTo(PurchaseOrderStatus.VALIDATED);
            // 10 × 2,35
            assertThat(summary.totalAmount()).isEqualByComparingTo("23.50");
        });
    }

    @Test
    void quantityOnOrder_keepsOnlyTheRequestedProductAndCountsOnlyOrdersAwaitingDelivery() {
        when(purchaseOrderLineRepository.sumQuantityOnOrderByProduct(PurchaseOrderStatus.AWAITING_DELIVERY))
                .thenReturn(List.of(new QuantityOnOrder(10L, 25), new QuantityOnOrder(11L, 4)));

        assertThat(purchaseOrderService.quantityOnOrder(10L)).isEqualTo(25);
        // Produit sans commande en cours : absent du résultat agrégé
        assertThat(purchaseOrderService.quantityOnOrder(12L)).isZero();
    }

    private PurchaseOrderService serviceWithThreshold(BigDecimal threshold) {
        return new PurchaseOrderService(purchaseOrderRepository, purchaseOrderLineRepository, supplierService,
                productService, userService, Clock.fixed(NOW, ZoneOffset.UTC), threshold);
    }

    /** Bon n° 5 validé aujourd'hui avec une ligne (livraison prévue dans 6 jours). */
    private PurchaseOrder validatedOrder() {
        PurchaseOrder order = draft(5L, supplier);
        addLine(order, 1L, mdf, 10, null);
        order.validate(AUTHOR, NOW, TODAY.plusDays(6), APPROVAL_THRESHOLD);
        return order;
    }

    /**
     * Le bon est trouvé par la lecture verrouillée (écritures) comme par la lecture du détail.
     * lenient : les tests de lecture seule n'utilisent pas la lecture verrouillée.
     */
    private PurchaseOrder givenOrder(PurchaseOrder order) {
        lenient().when(purchaseOrderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(purchaseOrderRepository.findDetailById(order.getId())).thenReturn(Optional.of(order));
        return order;
    }
}
