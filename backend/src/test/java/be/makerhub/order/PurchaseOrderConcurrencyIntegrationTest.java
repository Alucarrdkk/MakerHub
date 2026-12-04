package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
import org.springframework.http.HttpHeaders;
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
 * Accès simultanés aux bons de commande : génération des propositions, modifications d'un même bon et décisions
 * simultanées du circuit d'approbation (approbation et retrait de la même demande).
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
    private PurchaseOrderApprovalService purchaseOrderApprovalService;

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
                purchaseOrderApprovalService.validate(orderId, MAGASINIER);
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

    /**
     * A valide un brouillon et garde sa transaction ouverte ; pendant ce temps, B lance la génération des
     * propositions pour le fournisseur de ce brouillon, qui a un autre produit à commander.
     * La génération verrouille les bons en préparation AVANT de les lire : B attend la fin de A, voit alors le bon
     * VALIDÉ (exclu des bons en préparation) et met le produit à commander dans un NOUVEAU brouillon.
     * Sans ce verrou, B lirait encore « brouillon » et ajouterait sa ligne au bon déjà validé (au-delà du seuil
     * sans approbation, ou bon envoyé au fournisseur sans cette ligne).
     */
    @Test
    void generationDuringValidation_waitsAndNeverAddsLinesToTheValidatedOrder() throws Exception {
        ProposalPreview candidate = candidateOfASupplierWithoutOrderInPreparation();
        long supplierId = candidate.supplierId();
        // Brouillon avec un AUTRE produit du même fournisseur : la génération aurait une raison de le compléter
        Long otherProductId = jdbcTemplate.queryForObject(
                "SELECT min(id) FROM products WHERE supplier_id = ? AND id <> ?", Long.class,
                supplierId, candidate.productId());
        long orderId = purchaseOrderService.create(supplierId, MAGASINIER).id();
        purchaseOrderService.addLine(orderId, otherProductId, 1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch validatedButNotCommitted = new CountDownLatch(1);
            CountDownLatch commitValidation = new CountDownLatch(1);
            TransactionTemplate transaction = new TransactionTemplate(transactionManager);
            // Validé par le responsable : aucun seuil à considérer, seul le verrou est testé
            Future<?> validation = executor.submit(() -> transaction.executeWithoutResult(status -> {
                purchaseOrderApprovalService.validate(orderId, RESPONSABLE);
                validatedButNotCommitted.countDown();
                awaitQuietly(commitValidation);
            }));
            assertThat(validatedButNotCommitted.await(30, TimeUnit.SECONDS)).isTrue();

            Future<ProposalResponse> generation =
                    executor.submit(() -> orderProposalService.generateProposalsForSupplier(supplierId, MAGASINIER));
            // Tant que A n'a pas terminé, B reste bloqué sur le verrou du brouillon
            Thread.sleep(500);
            assertThat(generation.isDone()).isFalse();

            commitValidation.countDown();
            validation.get(30, TimeUnit.SECONDS);
            ProposalResponse response = generation.get(30, TimeUnit.SECONDS);

            assertThat(orderStatus(orderId)).isEqualTo("VALIDATED");
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM purchase_order_lines WHERE purchase_order_id = ?", Integer.class, orderId))
                    .isEqualTo(1);
            // Le produit à commander est bien proposé, mais dans un nouveau brouillon
            assertThat(response.createdLineCount()).isPositive();
            assertThat(response.orders()).isNotEmpty().allSatisfy(order -> {
                assertThat(order.id()).isNotEqualTo(orderId);
                assertThat(order.status()).isEqualTo(PurchaseOrderStatus.DRAFT);
            });
        } finally {
            executor.shutdownNow();
            jdbcTemplate.update("DELETE FROM purchase_orders WHERE id = ? OR (supplier_id = ? AND status = 'DRAFT')",
                    orderId, supplierId);
        }
    }

    /**
     * Le responsable approuve pendant que le magasinier retire sa demande, au même instant, par l'API.
     * Grâce au verrou du bon, l'une passe (200) et l'autre voit le nouveau statut (409). État final cohérent avec
     * la gagnante, et la demande d'approbation est marquée lue dans les deux cas.
     */
    @Test
    void simultaneousApprovalAndWithdrawal_oneSucceedsTheOtherIsRefused() throws Exception {
        long orderId = submittedOrderOf705Euros();
        String responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        String storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<Integer> approval = executor.submit(() -> postStatus(start, responsible, orderId, "approve"));
            Future<Integer> withdrawal = executor.submit(() -> postStatus(start, storekeeper, orderId, "withdraw"));
            start.countDown();

            int approvalStatus = approval.get(30, TimeUnit.SECONDS);
            int withdrawalStatus = withdrawal.get(30, TimeUnit.SECONDS);

            assertThat(List.of(approvalStatus, withdrawalStatus)).containsExactlyInAnyOrder(200, 409);
            String finalStatus = orderStatus(orderId);
            assertThat(finalStatus).isEqualTo(approvalStatus == 200 ? "VALIDATED" : "DRAFT");
            assertThat(unreadCount("APPROVAL_REQUESTED", orderId)).isZero();
            // Une décision n'est notifiée que si l'approbation l'a emporté
            assertThat(unreadCount("ORDER_APPROVED", orderId)).isEqualTo(approvalStatus == 200 ? 1 : 0);
        } finally {
            executor.shutdownNow();
            // Les notifications du bon disparaissent avec lui (ON DELETE CASCADE)
            jdbcTemplate.update("DELETE FROM purchase_orders WHERE id = ?", orderId);
        }
    }

    /**
     * Version déterministe : A approuve et garde sa transaction ouverte ; B veut retirer la demande. B attend
     * la fin de A sur le verrou du bon, relit le statut VALIDÉ et est refusé.
     */
    @Test
    void withdrawalDuringApproval_waitsAndIsRefused() throws Exception {
        long orderId = submittedOrderOf705Euros();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch approvedButNotCommitted = new CountDownLatch(1);
            CountDownLatch commitApproval = new CountDownLatch(1);
            TransactionTemplate transaction = new TransactionTemplate(transactionManager);
            Future<?> approval = executor.submit(() -> transaction.executeWithoutResult(status -> {
                purchaseOrderApprovalService.approve(orderId, RESPONSABLE);
                approvedButNotCommitted.countDown();
                awaitQuietly(commitApproval);
            }));
            assertThat(approvedButNotCommitted.await(30, TimeUnit.SECONDS)).isTrue();

            Future<PurchaseOrderDetail> withdrawal = executor.submit(() -> purchaseOrderApprovalService.withdraw(orderId));
            // Tant que A n'a pas terminé, B reste bloqué sur le verrou du bon
            Thread.sleep(500);
            assertThat(withdrawal.isDone()).isFalse();

            commitApproval.countDown();
            approval.get(30, TimeUnit.SECONDS);
            assertThatThrownBy(() -> withdrawal.get(30, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(BusinessRuleException.class);
            assertThat(orderStatus(orderId)).isEqualTo("VALIDATED");
        } finally {
            executor.shutdownNow();
            jdbcTemplate.update("DELETE FROM purchase_orders WHERE id = ?", orderId);
        }
    }

    /**
     * Produit que la génération proposerait maintenant (données de démo), d'un fournisseur sans bon en préparation
     * et qui fournit au moins un autre produit. Lu dans l'aperçu : aucun nom de produit écrit en dur.
     */
    private ProposalPreview candidateOfASupplierWithoutOrderInPreparation() {
        return orderProposalService.previewProposals().stream()
                .filter(preview -> preview.proposedQuantity() > 0 && !preview.alreadyInDraft())
                .filter(preview -> jdbcTemplate.queryForObject("""
                        SELECT count(*) FROM purchase_orders
                        WHERE supplier_id = ? AND status IN ('DRAFT', 'PENDING_APPROVAL')
                        """, Integer.class, preview.supplierId()) == 0)
                .filter(preview -> jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM products WHERE supplier_id = ?", Integer.class, preview.supplierId()) > 1)
                .findFirst()
                .orElseThrow(() -> new AssertionError("données de démo : aucun produit à commander utilisable"));
    }

    /** Bon d'Atelier Fournitures de 705,00 € (300 panneaux MDF), soumis par le magasinier et réellement enregistré. */
    private long submittedOrderOf705Euros() {
        Long supplierId = jdbcTemplate.queryForObject(
                "SELECT id FROM suppliers WHERE name = 'Atelier Fournitures'", Long.class);
        Long productId = jdbcTemplate.queryForObject(
                "SELECT id FROM products WHERE sku = 'CON-MDF-3MM'", Long.class);
        long orderId = purchaseOrderService.create(supplierId, MAGASINIER).id();
        purchaseOrderService.addLine(orderId, productId, 300);
        purchaseOrderApprovalService.submit(orderId, MAGASINIER);
        return orderId;
    }

    /** Envoie l'action dès le top départ et renvoie le code HTTP obtenu. */
    private int postStatus(CountDownLatch start, String bearer, long orderId, String action) throws Exception {
        start.await();
        return mockMvc.perform(post("/api/purchase-orders/%d/%s".formatted(orderId, action))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andReturn().getResponse().getStatus();
    }

    private String orderStatus(long orderId) {
        return jdbcTemplate.queryForObject("SELECT status FROM purchase_orders WHERE id = ?", String.class, orderId);
    }

    private int unreadCount(String type, long orderId) {
        return jdbcTemplate.queryForObject("""
                SELECT count(*) FROM notifications WHERE type = ? AND purchase_order_id = ? AND NOT is_read
                """, Integer.class, type, orderId);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
