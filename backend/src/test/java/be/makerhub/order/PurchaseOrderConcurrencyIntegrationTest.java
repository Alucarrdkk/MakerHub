package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import be.makerhub.IntegrationTest;
import be.makerhub.common.BusinessRuleException;
import be.makerhub.order.dto.ProposalResponse;
import be.makerhub.order.dto.PurchaseOrderDetail;

/**
 * Accès simultanés aux bons de commande : génération des propositions et modifications d'un même bon.
 *
 * Ces tests s'exécutent HORS de la transaction de test (NOT_SUPPORTED) : chaque thread doit avoir sa propre
 * transaction, sinon les verrous testés n'auraient rien à séparer. Les données sont donc réellement
 * enregistrées, et chaque test les supprime dans son bloc finally.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PurchaseOrderConcurrencyIntegrationTest extends IntegrationTest {

    @Autowired
    private OrderProposalService orderProposalService;

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    /**
     * Deux générations lancées au même instant (loquet commun) : grâce au verrou de génération, la seconde
     * attend la première puis voit ses brouillons. Aucun produit ne doit apparaître deux fois en brouillon,
     * et une seule des deux générations ajoute des lignes.
     */
    @Test
    void simultaneousGenerations_neverDuplicateAProductInDrafts() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Callable<ProposalResponse> generation = () -> {
                start.await();
                return orderProposalService.generateProposals(MAGASINIER);
            };
            Future<ProposalResponse> first = executor.submit(generation);
            Future<ProposalResponse> second = executor.submit(generation);
            start.countDown();

            int firstCount = first.get(30, TimeUnit.SECONDS).createdLineCount();
            int secondCount = second.get(30, TimeUnit.SECONDS).createdLineCount();

            List<Long> duplicatedProducts = jdbcTemplate.queryForList("""
                    SELECT l.product_id FROM purchase_order_lines l
                    JOIN purchase_orders o ON o.id = l.purchase_order_id
                    WHERE o.status = 'DRAFT'
                    GROUP BY l.product_id HAVING count(*) > 1
                    """, Long.class);
            assertThat(duplicatedProducts).isEmpty();
            assertThat(List.of(firstCount, secondCount)).containsOnlyOnce(0);
            Integer draftLines = jdbcTemplate.queryForObject("""
                    SELECT count(*) FROM purchase_order_lines l
                    JOIN purchase_orders o ON o.id = l.purchase_order_id WHERE o.status = 'DRAFT'
                    """, Integer.class);
            assertThat(draftLines).isEqualTo(firstCount + secondCount);
        } finally {
            executor.shutdownNow();
            // Le seed ne contient aucun brouillon : tous ceux présents viennent de ce test (lignes supprimées en cascade)
            jdbcTemplate.update("DELETE FROM purchase_orders WHERE status = 'DRAFT'");
        }
    }

    /**
     * A valide le bon et garde sa transaction ouverte ; pendant ce temps, B veut changer une quantité.
     * Le verrou du bon fait attendre B jusqu'à la fin de A ; B relit alors le statut VALIDÉ et est refusé.
     * Sans verrou, B lirait encore « brouillon » et modifierait la ligne d'un bon déjà validé.
     */
    @Test
    void quantityChangeDuringValidation_waitsAndIsRefused() throws Exception {
        Long supplierId = jdbcTemplate.queryForObject(
                "SELECT id FROM suppliers WHERE name = 'Atelier Fournitures'", Long.class);
        Long productId = jdbcTemplate.queryForObject(
                "SELECT id FROM products WHERE sku = 'CON-MDF-3MM'", Long.class);
        PurchaseOrderDetail draft = purchaseOrderService.create(supplierId, MAGASINIER);
        long orderId = draft.id();
        long lineId = purchaseOrderService.addLine(orderId, productId, 10).lines().getFirst().id();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch validatedButNotCommitted = new CountDownLatch(1);
            CountDownLatch commitValidation = new CountDownLatch(1);
            TransactionTemplate transaction = new TransactionTemplate(transactionManager);
            Future<?> validation = executor.submit(() -> transaction.executeWithoutResult(status -> {
                purchaseOrderService.validate(orderId);
                validatedButNotCommitted.countDown();
                awaitQuietly(commitValidation);
            }));
            assertThat(validatedButNotCommitted.await(30, TimeUnit.SECONDS)).isTrue();

            Future<PurchaseOrderDetail> quantityChange =
                    executor.submit(() -> purchaseOrderService.updateLine(orderId, lineId, 99));
            // Tant que A n'a pas terminé, B reste bloqué sur le verrou du bon
            Thread.sleep(500);
            assertThat(quantityChange.isDone()).isFalse();

            commitValidation.countDown();
            validation.get(30, TimeUnit.SECONDS);
            assertThatThrownBy(() -> quantityChange.get(30, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(BusinessRuleException.class);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT quantity_ordered FROM purchase_order_lines WHERE id = ?", Integer.class, lineId))
                    .isEqualTo(10);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT status FROM purchase_orders WHERE id = ?", String.class, orderId))
                    .isEqualTo("VALIDATED");
        } finally {
            executor.shutdownNow();
            jdbcTemplate.update("DELETE FROM purchase_orders WHERE id = ?", orderId);
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
