package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import be.makerhub.IntegrationTest;
import be.makerhub.notification.NotificationMessages;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderLineResponse;
import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Bon de démo « à approuver » du seed (R__demo_data.sql) : Matériaux Laser Wallonie, 150 panneaux de peuplier à
 * 3,20 € + 10 feuilles acryliques à 8,90 € = 569,00 €, soumis par le magasinier, avec sa demande d'approbation non
 * lue destinée aux responsables. Le texte de cette demande est recopié dans le seed : il doit rester identique à
 * celui que produit NotificationMessages (risque signalé dans la conception, §14).
 */
class DemoPendingOrderSeedIntegrationTest extends IntegrationTest {

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Test
    void seed_containsThePendingOrderOfMateriauxLaserWallonie() {
        PurchaseOrderDetail order = demoPendingOrder();

        assertThat(order.totalAmount()).isEqualByComparingTo("569.00");
        assertThat(order.totalAmount()).isGreaterThan(purchaseOrderService.approvalThreshold());
        assertThat(order.approvalRequired()).isTrue();
        assertThat(order.submittedAt()).isNotNull().isAfter(order.createdAt());
        assertThat(order.submittedByName()).isEqualTo("Marc Magasinier");
        assertThat(order.createdByName()).isEqualTo("Marc Magasinier");
        assertThat(order.validatedAt()).isNull();
        assertThat(order.validatedByName()).isNull();
        assertThat(order.expectedDeliveryDate()).isNull();
        assertThat(order.rejectionReason()).isNull();
        assertThat(order.lines())
                .extracting(PurchaseOrderLineResponse::sku, PurchaseOrderLineResponse::quantityOrdered,
                        PurchaseOrderLineResponse::quantityReceived, PurchaseOrderLineResponse::justification)
                .containsExactlyInAnyOrder(
                        tuple("ACR-3MM-CLR", 10, 0, null),
                        tuple("BOI-PEU-3MM", 150, 0, null));
        assertThat(order.lines()).allSatisfy(line ->
                assertThat(line.unitPrice()).isIn(new BigDecimal("3.20"), new BigDecimal("8.90")));
    }

    /** Demande non lue, visible par le responsable seul, au texte exact de NotificationMessages. */
    @Test
    void seed_containsTheApprovalRequestForResponsiblesOnly() throws Exception {
        PurchaseOrderDetail order = demoPendingOrder();

        List<Map<String, Object>> forResponsible = notificationsOf(bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD),
                order.id());
        List<Map<String, Object>> forStorekeeper = notificationsOf(bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD),
                order.id());

        assertThat(forStorekeeper).isEmpty();
        assertThat(forResponsible).hasSize(1);
        Map<String, Object> request = forResponsible.getFirst();
        assertThat(request.get("type")).isEqualTo("APPROVAL_REQUESTED");
        assertThat(request.get("read")).isEqualTo(false);
        assertThat(request.get("productId")).isNull();
        assertThat(request.get("message")).isEqualTo(NotificationMessages.approvalRequested(order));
    }

    /** Le bon de démo, retrouvé par le filtre « à approuver » et le nom du fournisseur (sa référence n'est pas fixe). */
    private PurchaseOrderDetail demoPendingOrder() {
        List<PurchaseOrderSummary> pending = purchaseOrderService
                .search(PurchaseOrderStatus.PENDING_APPROVAL, "Matériaux Laser Wallonie", 0, 100).content();
        assertThat(pending).as("bon à approuver du seed").hasSize(1);
        return purchaseOrderService.findById(pending.getFirst().id());
    }

    private List<Map<String, Object>> notificationsOf(String bearer, long orderId) throws Exception {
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
