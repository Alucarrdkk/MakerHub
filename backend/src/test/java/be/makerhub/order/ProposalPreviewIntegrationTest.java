package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import be.makerhub.IntegrationTest;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.order.dto.ProposalResponse;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderLineResponse;
import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Méthodes ajoutées au moteur de propositions pour l'assistant IA et le rapport, sur les données de démo :
 * l'aperçu (lecture seule) donne exactement ce que la génération écrirait ; la génération limitée à un
 * fournisseur suit les mêmes règles que la génération complète.
 */
class ProposalPreviewIntegrationTest extends IntegrationTest {

    @Autowired
    private OrderProposalService orderProposalService;
    @Autowired
    private PurchaseOrderService purchaseOrderService;
    @Autowired
    private ForecastService forecastService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    @Test
    void preview_coversEveryProductThatIsNotOkAndWritesNothing() {
        long ordersBefore = orderCount();

        List<ProposalPreview> previews = orderProposalService.previewProposals();

        assertThat(previews).extracting(ProposalPreview::productId)
                .containsExactlyInAnyOrderElementsOf(forecastService.findAll().stream()
                        .filter(forecast -> forecast.status() != ForecastStatus.OK)
                        .map(forecast -> forecast.productId()).toList());
        assertThat(previews).allSatisfy(preview -> {
            assertThat(preview.proposedQuantity()).isNotNegative();
            assertThat(preview.justification()).startsWith("Consommation moyenne");
        });
        assertThat(orderCount()).isEqualTo(ordersBefore);
    }

    /** Les quantités positives de l'aperçu sont exactement les lignes que la génération crée, justification comprise. */
    @Test
    void preview_announcesExactlyWhatTheGenerationCreates() {
        Map<Long, ProposalPreview> expected = orderProposalService.previewProposals().stream()
                .filter(preview -> preview.proposedQuantity() > 0 && !preview.alreadyInDraft())
                .collect(Collectors.toMap(ProposalPreview::productId, preview -> preview));

        ProposalResponse response = orderProposalService.generateProposals(MAGASINIER);

        List<PurchaseOrderLineResponse> lines = linesOf(response);
        assertThat(lines).hasSize(expected.size()).hasSize(response.createdLineCount());
        assertThat(lines).allSatisfy(line -> {
            ProposalPreview preview = expected.get(line.productId());
            assertThat(line.quantityOrdered()).as(line.sku()).isEqualTo(preview.proposedQuantity());
            assertThat(line.justification()).as(line.sku()).isEqualTo(preview.justification());
        });
    }

    /** Après la génération, l'aperçu signale les produits déjà en brouillon (la génération les ignorerait). */
    @Test
    void preview_afterGeneration_marksProductsAlreadyInDraft() {
        List<Long> generated = linesOf(orderProposalService.generateProposals(MAGASINIER)).stream()
                .map(PurchaseOrderLineResponse::productId).toList();

        Map<Long, Boolean> inDraft = orderProposalService.previewProposals().stream()
                .collect(Collectors.toMap(ProposalPreview::productId, ProposalPreview::alreadyInDraft));

        assertThat(generated).isNotEmpty().allSatisfy(productId -> assertThat(inDraft.get(productId)).isTrue());
    }

    /**
     * Seed : BOI-PEU-3MM (au seuil ou dessous, donc jamais OK) est dans le bon à approuver de démo. L'aperçu le
     * marque « déjà prévu » (alreadyInDraft = déjà dans un brouillon OU un bon à approuver).
     */
    @Test
    void preview_marksTheProductOfThePendingOrderAsAlreadyPlanned() {
        Long poplarId = jdbcTemplate.queryForObject("SELECT id FROM products WHERE sku = 'BOI-PEU-3MM'", Long.class);

        ProposalPreview poplar = orderProposalService.previewProposals().stream()
                .filter(preview -> preview.productId().equals(poplarId))
                .findFirst().orElseThrow(() -> new AssertionError("BOI-PEU-3MM absent de l'aperçu"));

        assertThat(poplar.alreadyInDraft()).isTrue();
    }

    @Test
    void generateForSupplier_proposesOnlyThatSupplierProducts() {
        long supplierId = supplierId("Filaments Benelux");

        ProposalResponse response = orderProposalService.generateProposalsForSupplier(supplierId, MAGASINIER);

        assertThat(response.orders()).singleElement().satisfies(order -> {
            assertThat(order.supplierId()).isEqualTo(supplierId);
            assertThat(order.status()).isEqualTo(PurchaseOrderStatus.DRAFT);
        });
        assertThat(response.createdLineCount()).isPositive();
        assertThat(draftSuppliers()).containsExactly(supplierId);
    }

    /** Relancée, elle ne crée rien : tous les produits du fournisseur sont déjà dans son brouillon. */
    @Test
    void generateForSupplier_twice_createsNothingTheSecondTime() {
        long supplierId = supplierId("Filaments Benelux");
        orderProposalService.generateProposalsForSupplier(supplierId, MAGASINIER);

        ProposalResponse second = orderProposalService.generateProposalsForSupplier(supplierId, MAGASINIER);

        assertThat(second.orders()).isEmpty();
        assertThat(second.createdLineCount()).isZero();
    }

    /** La génération complète, ensuite, ne reprend pas les produits du fournisseur déjà en brouillon. */
    @Test
    void generateForSupplier_thenFullGeneration_neverDuplicatesAProduct() {
        orderProposalService.generateProposalsForSupplier(supplierId("Filaments Benelux"), MAGASINIER);

        orderProposalService.generateProposals(MAGASINIER);

        entityManager.flush();
        assertThat(jdbcTemplate.queryForList("""
                SELECT l.product_id FROM purchase_order_lines l JOIN purchase_orders o ON o.id = l.purchase_order_id
                WHERE o.status = 'DRAFT' GROUP BY l.product_id HAVING count(*) > 1""", Long.class)).isEmpty();
        assertThat(jdbcTemplate.queryForList("""
                SELECT supplier_id FROM purchase_orders WHERE status = 'DRAFT'
                GROUP BY supplier_id HAVING count(*) > 1""", Long.class)).isEmpty();
    }

    @Test
    void generateForSupplier_withUnknownSupplier_throwsNotFound() {
        long unknown = jdbcTemplate.queryForObject("SELECT max(id) + 1000 FROM suppliers", Long.class);

        assertThatThrownBy(() -> orderProposalService.generateProposalsForSupplier(unknown, MAGASINIER))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Fournisseur introuvable (id " + unknown + ")");
    }

    private List<PurchaseOrderLineResponse> linesOf(ProposalResponse response) {
        return response.orders().stream()
                .map(PurchaseOrderSummary::id)
                .map(purchaseOrderService::findById)
                .map(PurchaseOrderDetail::lines)
                .flatMap(List::stream)
                .toList();
    }

    private List<Long> draftSuppliers() {
        entityManager.flush();
        return jdbcTemplate.queryForList("SELECT DISTINCT supplier_id FROM purchase_orders WHERE status = 'DRAFT'",
                Long.class);
    }

    private long orderCount() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM purchase_orders", Long.class);
    }

    private long supplierId(String name) {
        return jdbcTemplate.queryForObject("SELECT id FROM suppliers WHERE name = ?", Long.class, name);
    }
}
