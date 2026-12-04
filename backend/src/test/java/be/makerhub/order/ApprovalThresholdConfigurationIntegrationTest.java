package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import be.makerhub.ai.AiIntegrationTest;
import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Le seuil d'approbation est LU dans la configuration (app.orders.approval-threshold), jamais écrit dans le code :
 * avec un seuil de 1 000 € (au lieu de 500,00 € dans les autres tests), le détail des bons, la validation, la
 * soumission, les messages d'erreur et les consignes de l'assistant suivent tous cette valeur.
 *
 * Hérite d'AiIntegrationTest (modèle scripté, aucune clé réelle) pour lire les consignes envoyées au modèle.
 * Montants (Atelier Fournitures) : 300 panneaux MDF à 2,35 € = 705,00 € ; + 12 plateaux PEI à 29,00 € = 1 053,00 €.
 */
@TestPropertySource(properties = "app.orders.approval-threshold=1000")
class ApprovalThresholdConfigurationIntegrationTest extends AiIntegrationTest {

    private static final String NBSP = " ";

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    private String storekeeper;

    @BeforeEach
    void logIn() throws Exception {
        storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
    }

    /** « 1000 » est ramené aux centimes et exposé dans le détail. */
    @Test
    void threshold_isReadFromTheConfiguration() throws Exception {
        assertThat(purchaseOrderService.approvalThreshold()).isEqualByComparingTo("1000.00");
        long orderId = draftOf(300, 0);

        detail(orderId)
                .andExpect(jsonPath("$.approvalThreshold").value(1000.0))
                .andExpect(jsonPath("$.approvalRequired").value(false));
    }

    /** 705,00 € : au-delà de 500 € mais sous le seuil configuré, le magasinier valide lui-même. */
    @Test
    void orderUnderTheConfiguredThreshold_isValidatedByTheStorekeeper() throws Exception {
        long orderId = draftOf(300, 0);

        action(orderId, "validate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"));
    }

    @Test
    void orderUnderTheConfiguredThreshold_cannotBeSubmitted() throws Exception {
        long orderId = draftOf(300, 0);

        action(orderId, "submit")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId) + " s'élève à 705,00" + NBSP
                        + "€, sans dépasser le seuil d'approbation de 1" + NBSP + "000,00" + NBSP
                        + "€ : validez-le directement."));
    }

    @Test
    void orderAboveTheConfiguredThreshold_isForbiddenToTheStorekeeper() throws Exception {
        long orderId = draftOf(300, 12);

        action(orderId, "validate")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Le bon " + referenceOf(orderId) + " s'élève à 1" + NBSP
                        + "053,00" + NBSP + "€, au-delà du seuil d'approbation de 1" + NBSP + "000,00" + NBSP
                        + "€ : seul un responsable peut le valider. Soumettez-le à son approbation."));
        action(orderId, "submit")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));
    }

    /**
     * Seuil modifié pendant l'attente : le bon de démo (569,00 €, soumis sous l'ancien seuil) reste à approuver et
     * s'approuve normalement — l'approbation ne relit pas le seuil.
     */
    @Test
    void orderSubmittedUnderAnotherThreshold_canStillBeApproved() throws Exception {
        List<PurchaseOrderSummary> pending = purchaseOrderService
                .search(PurchaseOrderStatus.PENDING_APPROVAL, "Matériaux Laser Wallonie", 0, 1).content();
        assertThat(pending).as("bon à approuver du seed").isNotEmpty();

        mockMvc.perform(post("/api/purchase-orders/%d/approve".formatted(pending.getFirst().id()))
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.approvalRequired").value(false));
    }

    /** Les consignes de l'assistant donnent le seuil configuré et lui interdisent les décisions du circuit. */
    @Test
    void assistantInstructions_giveTheConfiguredThresholdAndForbidApprovalDecisions() throws Exception {
        model.thenReply("ok");

        mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\": \"Quels bons attendent mon approbation ?\"}"))
                .andExpect(status().isOk());

        Message system = model.lastPrompt().getInstructions().getFirst();
        assertThat(system.getMessageType()).isEqualTo(MessageType.SYSTEM);
        assertThat(system.getText())
                .contains("Seuil d'approbation des bons de commande : 1" + NBSP + "000,00" + NBSP + "€")
                .contains("Tu ne valides, ne soumets, n'approuves, ne refuses, n'annules")
                .doesNotContain("500,00");
    }

    // ---------- Outils ----------

    /** Brouillon d'Atelier Fournitures : panneaux MDF (2,35 €) et, si plates > 0, plateaux PEI (29,00 €). */
    private long draftOf(int mdfQuantity, int plates) throws Exception {
        String body = mockMvc.perform(post("/api/purchase-orders").header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierIdByName(storekeeper, "Atelier Fournitures"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = ((Number) JsonPath.read(body, "$.id")).longValue();
        addLine(orderId, "CON-MDF-3MM", mdfQuantity);
        if (plates > 0) {
            addLine(orderId, "CON-PEI-235", plates);
        }
        return orderId;
    }

    private void addLine(long orderId, String sku, int quantity) throws Exception {
        mockMvc.perform(post("/api/purchase-orders/%d/lines".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\": %d, \"quantity\": %d}".formatted(productIdBySku(storekeeper, sku), quantity)))
                .andExpect(status().isCreated());
    }

    private ResultActions action(long orderId, String action) throws Exception {
        return mockMvc.perform(post("/api/purchase-orders/%d/%s".formatted(orderId, action))
                .header(HttpHeaders.AUTHORIZATION, storekeeper));
    }

    private ResultActions detail(long orderId) throws Exception {
        return mockMvc.perform(get("/api/purchase-orders/" + orderId).header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk());
    }

    private String referenceOf(long orderId) throws Exception {
        return JsonPath.read(detail(orderId).andReturn().getResponse().getContentAsString(), "$.reference");
    }
}
