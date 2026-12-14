package be.makerhub.order;

import static be.makerhub.order.OrderTestData.APPROVAL_THRESHOLD;
import static be.makerhub.order.OrderTestData.AUTHOR;
import static be.makerhub.order.OrderTestData.NOW;
import static be.makerhub.order.OrderTestData.addLine;
import static be.makerhub.order.OrderTestData.draft;
import static be.makerhub.order.OrderTestData.product;
import static be.makerhub.order.OrderTestData.supplier;
import static be.makerhub.order.OrderTestData.ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.ReceptionLineRequest;
import be.makerhub.product.Product;
import be.makerhub.stock.MovementType;
import be.makerhub.stock.StockMovementService;
import be.makerhub.supplier.Supplier;

/**
 * Tests unitaires de la réception et du solde : ReceptionService et règles portées par PurchaseOrder
 * (statut réceptionnable, reste à recevoir, nouveau statut). PurchaseOrderService et StockMovementService
 * sont simulés ; horloge FIXE au 10/11/2026.
 *
 * Bon n° 5 utilisé par les tests : validé, ligne 1 = 10 panneaux MDF, ligne 2 = 6 flacons d'alcool.
 */
@ExtendWith(MockitoExtension.class)
class ReceptionServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    private static final String RECEPTION_REASON = "Réception du bon BC-2026-0005";

    private final Supplier supplier = supplier(1L, "Atelier Fournitures", 6);
    private final Product mdf = product(10L, "Panneau MDF", supplier, 40, 15, 10, "2.35");
    private final Product alcohol = product(11L, "Alcool", supplier, 3, 3, 6, "9.80");

    @Mock
    private PurchaseOrderService purchaseOrderService;

    @Mock
    private StockMovementService stockMovementService;

    private ReceptionService receptionService;

    @BeforeEach
    void setUp() {
        receptionService = new ReceptionService(purchaseOrderService, stockMovementService);
    }

    // ---------- Réception ----------

    @Test
    void receive_everythingRemaining_marksOrderReceivedAndRecordsOneEntryPerLine() {
        PurchaseOrder order = givenLockedOrder(validatedOrder());

        PurchaseOrderDetail detail = receptionService.receive(5L,
                List.of(new ReceptionLineRequest(1L, 10), new ReceptionLineRequest(2L, 6)), "magasinier");

        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.RECEIVED);
        assertThat(detail.lines()).extracting(line -> line.quantityReceived()).containsExactlyInAnyOrder(10, 6);
        assertThat(detail.lines()).extracting(line -> line.remainingQuantity()).containsOnly(0);
        // Le stock passe uniquement par les mouvements : une entrée par ligne, motif et auteur renseignés
        verify(stockMovementService).recordMovement(10L, MovementType.IN, 10, RECEPTION_REASON, "magasinier");
        verify(stockMovementService).recordMovement(11L, MovementType.IN, 6, RECEPTION_REASON, "magasinier");
        assertThat(order.isFullyReceived()).isTrue();
    }

    @Test
    void receive_partOfTheOrder_marksOrderPartiallyReceived() {
        PurchaseOrder order = givenLockedOrder(validatedOrder());

        // Seule la ligne 1 est livrée, et seulement en partie ; la ligne 2, non mentionnée, n'a rien reçu
        PurchaseOrderDetail detail = receptionService.receive(5L, List.of(new ReceptionLineRequest(1L, 4)), "magasinier");

        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.PARTIALLY_RECEIVED);
        assertThat(order.getLine(1L).getQuantityReceived()).isEqualTo(4);
        assertThat(order.getLine(1L).getRemainingQuantity()).isEqualTo(6);
        assertThat(order.getLine(2L).getQuantityReceived()).isZero();
        // Reste exposé dans le DTO (lignes triées par nom : Alcool, puis Panneau MDF)
        assertThat(detail.lines()).extracting(line -> line.remainingQuantity()).containsExactly(6, 6);
        verify(stockMovementService).recordMovement(10L, MovementType.IN, 4, RECEPTION_REASON, "magasinier");
        verify(stockMovementService, never()).recordMovement(
                eq(11L), any(), anyInt(), anyString(), anyString());
    }

    @Test
    void secondReception_completingTheRest_marksOrderReceived() {
        PurchaseOrder order = givenLockedOrder(validatedOrder());
        receptionService.receive(5L, List.of(new ReceptionLineRequest(1L, 4)), "magasinier");

        PurchaseOrderDetail detail = receptionService.receive(5L,
                List.of(new ReceptionLineRequest(1L, 6), new ReceptionLineRequest(2L, 6)), "responsable");

        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.RECEIVED);
        assertThat(order.getLine(1L).getQuantityReceived()).isEqualTo(10);
        verify(stockMovementService).recordMovement(10L, MovementType.IN, 6, RECEPTION_REASON, "responsable");
    }

    /** Lignes demandées dans le désordre : les entrées de stock suivent toujours l'ordre des id de produit. */
    @Test
    void receive_recordsStockEntriesSortedByProductId_toAvoidDeadlocks() {
        givenLockedOrder(validatedOrder());

        // Ligne 2 (alcool, produit 11) avant la ligne 1 (MDF, produit 10)
        receptionService.receive(5L,
                List.of(new ReceptionLineRequest(2L, 6), new ReceptionLineRequest(1L, 10)), "magasinier");

        InOrder movements = inOrder(stockMovementService);
        movements.verify(stockMovementService).recordMovement(10L, MovementType.IN, 10, RECEPTION_REASON, "magasinier");
        movements.verify(stockMovementService).recordMovement(11L, MovementType.IN, 6, RECEPTION_REASON, "magasinier");
    }

    @Test
    void receive_partiallyReceivedOrderWithoutCompletingIt_staysPartiallyReceived() {
        givenLockedOrder(validatedOrder());
        receptionService.receive(5L, List.of(new ReceptionLineRequest(1L, 10)), "magasinier");

        PurchaseOrderDetail detail = receptionService.receive(5L, List.of(new ReceptionLineRequest(2L, 5)), "magasinier");

        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.PARTIALLY_RECEIVED);
    }

    @Test
    void receive_aboveRemainingQuantity_isRefusedAndChangesNothing() {
        PurchaseOrder order = givenLockedOrder(validatedOrder());

        // La ligne 1 est correcte, mais la ligne 2 dépasse : AUCUNE des deux n'est appliquée
        assertThatThrownBy(() -> receptionService.receive(5L,
                List.of(new ReceptionLineRequest(1L, 3), new ReceptionLineRequest(2L, 7)), "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Produit « Alcool » : impossible de réceptionner 7, il reste 6 à recevoir");

        assertThat(order.getLine(1L).getQuantityReceived()).isZero();
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
        verifyNoInteractions(stockMovementService);
    }

    @Test
    void receive_aboveRemainingAfterAPartialReception_reportsWhatIsLeft() {
        givenLockedOrder(validatedOrder());
        receptionService.receive(5L, List.of(new ReceptionLineRequest(1L, 8)), "magasinier");

        assertThatThrownBy(() -> receptionService.receive(5L, List.of(new ReceptionLineRequest(1L, 3)), "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Produit « Panneau MDF » : impossible de réceptionner 3, il reste 2 à recevoir");
    }

    @Test
    void receive_draft_isRefused() {
        PurchaseOrder order = draft(5L, supplier);
        addLine(order, 1L, mdf, 10, null);
        givenLockedOrder(order);

        assertThatThrownBy(() -> receptionService.receive(5L, List.of(new ReceptionLineRequest(1L, 1)), "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « brouillon » : "
                        + "seul un bon validé ou partiellement reçu peut être réceptionné");
        verifyNoInteractions(stockMovementService);
    }

    @Test
    void receive_cancelledReceivedOrClosedOrder_isRefused() {
        PurchaseOrder cancelled = validatedOrder();
        cancelled.cancel();
        PurchaseOrder received = validatedOrder();
        received.receive(Map.of(1L, 10, 2L, 6));
        PurchaseOrder closed = validatedOrder();
        closed.receive(Map.of(1L, 1));
        closed.close();

        assertThatThrownBy(() -> cancelled.receive(Map.of(1L, 1)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « annulé »");
        assertThatThrownBy(() -> received.receive(Map.of(1L, 1)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « reçu »");
        assertThatThrownBy(() -> closed.receive(Map.of(1L, 1)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « soldé »");
    }

    @Test
    void receive_lineOfAnotherOrder_throwsResourceNotFoundExceptionAndChangesNothing() {
        PurchaseOrder order = givenLockedOrder(validatedOrder());

        assertThatThrownBy(() -> receptionService.receive(5L,
                List.of(new ReceptionLineRequest(1L, 2), new ReceptionLineRequest(99L, 1)), "magasinier"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Ligne introuvable (id 99) dans le bon BC-2026-0005");
        assertThat(order.getLine(1L).getQuantityReceived()).isZero();
        verifyNoInteractions(stockMovementService);
    }

    @Test
    void receive_sameLineTwice_isRefusedBeforeLoadingTheOrder() {
        assertThatThrownBy(() -> receptionService.receive(5L,
                List.of(new ReceptionLineRequest(1L, 2), new ReceptionLineRequest(1L, 3)), "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("La ligne (id 1) figure plusieurs fois dans la réception : indiquez sa quantité une seule fois");
        verify(purchaseOrderService, never()).getOrderForUpdate(anyLong());
        verifyNoInteractions(stockMovementService);
    }

    @Test
    void receive_withoutAnyLineOrWithZeroQuantity_isRefusedByTheOrder() {
        // Garde-fous de l'entité pour les appels qui ne passent pas par la validation HTTP (ex. assistant IA)
        PurchaseOrder order = validatedOrder();

        assertThatThrownBy(() -> order.receive(Map.of()))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Aucune quantité reçue : indiquez au moins une ligne livrée");
        assertThatThrownBy(() -> order.receive(Map.of(1L, 0)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Produit « Panneau MDF » : la quantité reçue doit être d'au moins 1");
        assertThat(order.getStatus()).isEqualTo(PurchaseOrderStatus.VALIDATED);
    }

    // ---------- Solde ----------

    @Test
    void close_partiallyReceivedOrder_becomesClosedAndIsNoLongerAwaited() {
        PurchaseOrder order = givenLockedOrder(validatedOrder());
        order.receive(Map.of(1L, 4));

        PurchaseOrderDetail detail = receptionService.close(5L);

        assertThat(detail.status()).isEqualTo(PurchaseOrderStatus.CLOSED);
        // Plus rien n'est attendu : jamais en retard, reliquat exclu du « déjà en commande »
        assertThat(order.isLate(order.getExpectedDeliveryDate().plusDays(30))).isFalse();
        assertThat(PurchaseOrderStatus.AWAITING_DELIVERY).doesNotContain(PurchaseOrderStatus.CLOSED);
        // Un bon soldé reste exportable en PDF
        order.requireExportable();
    }

    @Test
    void close_validatedOrder_isRefused() {
        givenLockedOrder(validatedOrder());

        assertThatThrownBy(() -> receptionService.close(5L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Le bon BC-2026-0005 a le statut « validé » : seul un bon partiellement reçu peut être "
                        + "soldé (un bon validé dont rien n'est arrivé s'annule)");
    }

    @Test
    void close_receivedOrAlreadyClosedOrder_isRefused() {
        PurchaseOrder received = validatedOrder();
        received.receive(Map.of(1L, 10, 2L, 6));
        PurchaseOrder closed = validatedOrder();
        closed.receive(Map.of(1L, 1));
        closed.close();

        assertThatThrownBy(received::close)
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « reçu »");
        assertThatThrownBy(closed::close)
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageStartingWith("Le bon BC-2026-0005 a le statut « soldé »");
    }

    @Test
    void isLate_neverForAReceivedOrder() {
        PurchaseOrder order = validatedOrder();
        LocalDate afterExpectedDate = order.getExpectedDeliveryDate().plusDays(1);
        order.receive(Map.of(1L, 4));
        // Partiellement reçu : le reste est encore attendu, le bon peut donc être en retard
        assertThat(order.isLate(afterExpectedDate)).isTrue();

        order.receive(Map.of(1L, 6, 2L, 6));

        assertThat(order.isLate(afterExpectedDate)).isFalse();
    }

    /** Bon n° 5 validé aujourd'hui : ligne 1 = 10 panneaux MDF, ligne 2 = 6 flacons d'alcool. */
    private PurchaseOrder validatedOrder() {
        PurchaseOrder order = draft(5L, supplier);
        addLine(order, 1L, mdf, 10, null);
        addLine(order, 2L, alcohol, 6, null);
        order.validate(AUTHOR, NOW, TODAY.plusDays(6), APPROVAL_THRESHOLD);
        return order;
    }

    /**
     * Le bon est renvoyé par la lecture verrouillée, comme pour toute écriture ; sa réponse est construite par
     * PurchaseOrderService.toDetail (lenient : une réception refusée n'en construit pas).
     */
    private PurchaseOrder givenLockedOrder(PurchaseOrder order) {
        when(purchaseOrderService.getOrderForUpdate(order.getId())).thenReturn(order);
        lenient().when(purchaseOrderService.toDetail(order))
                .thenAnswer(invocation -> PurchaseOrderMapper.toDetail(order, TODAY, ZONE, APPROVAL_THRESHOLD));
        return order;
    }
}
