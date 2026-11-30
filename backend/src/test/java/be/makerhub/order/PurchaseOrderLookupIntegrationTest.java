package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import be.makerhub.IntegrationTest;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.supplier.SupplierService;
import be.makerhub.supplier.dto.SupplierResponse;

/**
 * Lectures ajoutées pour l'assistant IA et le rapport hebdomadaire, sur les données de démo, comparées à des
 * requêtes SQL écrites indépendamment : bon par référence, bons validés sur une période, quantité en commande,
 * recherche de fournisseurs.
 */
class PurchaseOrderLookupIntegrationTest extends IntegrationTest {

    @Autowired
    private PurchaseOrderService purchaseOrderService;
    @Autowired
    private SupplierService supplierService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private Clock clock;

    @Test
    void findByReference_ignoresCaseAndSpacesAndReturnsTheFullDetail() {
        Map<String, Object> order = jdbcTemplate.queryForMap(
                "SELECT id, reference FROM purchase_orders WHERE status = 'VALIDATED' ORDER BY id LIMIT 1");
        long id = ((Number) order.get("id")).longValue();
        String reference = (String) order.get("reference");

        PurchaseOrderDetail detail = purchaseOrderService.findByReference("  " + reference.toLowerCase() + " ");

        assertThat(detail).isEqualTo(purchaseOrderService.findById(id));
        assertThat(detail.lines()).isNotEmpty();
    }

    @Test
    void findByReference_withUnknownReference_throwsNotFound() {
        assertThatThrownBy(() -> purchaseOrderService.findByReference("BC-1999-0001"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Bon de commande introuvable (référence BC-1999-0001)");
    }

    /** Période [from, to[ sur 90 jours : mêmes bons, même ordre (validation croissante) que la requête SQL. */
    @Test
    void findValidatedBetween_returnsTheOrdersValidatedInThePeriodInOrder() {
        Instant to = clock.instant().truncatedTo(ChronoUnit.DAYS);
        Instant from = to.minus(90, ChronoUnit.DAYS);
        List<Long> expected = jdbcTemplate.queryForList("""
                SELECT id FROM purchase_orders WHERE validated_at >= ? AND validated_at < ?
                ORDER BY validated_at, id""", Long.class, Timestamp.from(from), Timestamp.from(to));

        List<PurchaseOrderSummary> orders = purchaseOrderService.findValidatedBetween(from, to);

        assertThat(orders).extracting(PurchaseOrderSummary::id).containsExactlyElementsOf(expected).isNotEmpty();
        // Le statut actuel est fourni (un bon annulé depuis peut y figurer : l'appelant décide)
        assertThat(orders).allSatisfy(order -> assertThat(order.status()).isNotEqualTo(PurchaseOrderStatus.DRAFT));
    }

    /** Bornes : un bon validé exactement à « to » est exclu, exactement à « from » inclus. */
    @Test
    void findValidatedBetween_includesFromAndExcludesTo() {
        Instant validatedAt = jdbcTemplate.queryForObject(
                "SELECT validated_at FROM purchase_orders WHERE validated_at IS NOT NULL ORDER BY id LIMIT 1",
                Timestamp.class).toInstant();

        assertThat(purchaseOrderService.findValidatedBetween(validatedAt, validatedAt.plusSeconds(1)))
                .extracting(order -> order.validatedAt()).contains(validatedAt);
        assertThat(purchaseOrderService.findValidatedBetween(validatedAt.minusSeconds(1), validatedAt))
                .extracting(order -> order.validatedAt()).doesNotContain(validatedAt);
    }

    /** « Déjà en commande » = commandé − reçu sur les bons validés ou partiellement reçus, produit par produit. */
    @Test
    void quantityOnOrder_matchesTheSqlSumForEveryProduct() {
        Map<Long, Long> expected = jdbcTemplate.queryForList("""
                SELECT p.id AS product_id, coalesce(sum(l.quantity_ordered - l.quantity_received)
                       FILTER (WHERE o.status IN ('VALIDATED', 'PARTIALLY_RECEIVED')), 0) AS on_order
                FROM products p
                LEFT JOIN purchase_order_lines l ON l.product_id = p.id
                LEFT JOIN purchase_orders o ON o.id = l.purchase_order_id
                GROUP BY p.id""").stream()
                .collect(Collectors.toMap(row -> ((Number) row.get("product_id")).longValue(),
                        row -> ((Number) row.get("on_order")).longValue()));

        expected.forEach((productId, quantity) -> assertThat(purchaseOrderService.quantityOnOrder(productId))
                .as("produit %d", productId).isEqualTo(quantity));
        // Données de démo : au moins un produit attendu (ex. ESP32 du bon en retard)
        assertThat(expected.values()).anySatisfy(quantity -> assertThat(quantity).isPositive());
    }

    @Test
    void supplierSearch_containsTextIgnoringCaseSortedByName() {
        List<String> expected = jdbcTemplate.queryForList(
                "SELECT name FROM suppliers WHERE name ILIKE '%ex%' ORDER BY name", String.class);

        List<SupplierResponse> suppliers = supplierService.search(" EX ");

        assertThat(suppliers).extracting(SupplierResponse::name).containsExactlyElementsOf(expected)
                .contains("Visserie Express");
        assertThat(supplierService.search("introuvable-xyz")).isEmpty();
        assertThat(supplierService.search(null)).hasSameSizeAs(supplierService.findAll());
    }
}
