package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.user.Role;

/**
 * Collecteur d'une question : chaque source une seule fois, dans l'ordre ; un brouillon complété deux fois
 * n'apparaît qu'une fois, dans son dernier état.
 */
class AssistantTurnTest {

    @Test
    void sources_areUniqueInOrderOfFirstUse() {
        AssistantTurn turn = new AssistantTurn("magasinier", Role.MAGASINIER);

        turn.addSource("Recherche de fournisseurs");
        turn.addSource("Produits à commander");
        turn.addSource("Recherche de fournisseurs");

        assertThat(turn.sources()).containsExactly("Recherche de fournisseurs", "Produits à commander");
    }

    @Test
    void draftCompletedTwice_appearsOnceWithItsLatestState() {
        AssistantTurn turn = new AssistantTurn("magasinier", Role.MAGASINIER);

        turn.addDraftOrder(draft(7L, 1));
        turn.addDraftOrder(draft(8L, 2));
        turn.addDraftOrder(draft(7L, 3));

        assertThat(turn.draftOrders()).extracting(PurchaseOrderSummary::id).containsExactly(8L, 7L);
        assertThat(turn.draftOrders().getLast().lineCount()).isEqualTo(3);
    }

    /** Les listes renvoyées sont des copies non modifiables : la réponse ne peut pas être altérée après coup. */
    @Test
    void returnedListsCannotBeModified() {
        AssistantTurn turn = new AssistantTurn("magasinier", Role.MAGASINIER);
        turn.addSource("Vue d'ensemble du stock");

        assertThatThrownBy(() -> turn.sources().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> turn.draftOrders().add(draft(1L, 1)))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(turn.sources()).containsExactly("Vue d'ensemble du stock");
    }

    private static PurchaseOrderSummary draft(Long id, int lineCount) {
        return new PurchaseOrderSummary(id, "BC-2026-000" + id, 3L, "Visserie Express", PurchaseOrderStatus.DRAFT,
                Instant.parse("2026-11-30T09:00:00Z"), null, null, false, lineCount, new BigDecimal("10.00"), null);
    }
}
