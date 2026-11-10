package be.makerhub.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.IntegrationTest;

/**
 * Vérifications simultanées des notifications (deux clics sur « Vérifier maintenant », ou la tâche de 7 h
 * pendant un clic).
 *
 * Exécuté HORS de la transaction de test (NOT_SUPPORTED) : chaque thread doit avoir sa propre transaction,
 * sinon le verrou testé n'aurait rien à séparer. Les notifications sont donc réellement enregistrées,
 * et le test les supprime dans son bloc finally.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class NotificationConcurrencyIntegrationTest extends IntegrationTest {

    @Autowired
    private NotificationCheckService notificationCheckService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * Deux vérifications lancées au même instant (loquet commun) : grâce au verrou, la seconde attend la première
     * puis voit ses notifications non lues. Aucune situation n'est notifiée deux fois.
     */
    @Test
    void simultaneousChecks_neverCreateDuplicates() throws Exception {
        // Seules les notifications créées par ce test seront supprimées à la fin
        long lastIdBefore = jdbcTemplate.queryForObject("SELECT coalesce(max(id), 0) FROM notifications", Long.class);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Callable<Integer> check = () -> {
                start.await();
                return notificationCheckService.checkNow();
            };
            Future<Integer> first = executor.submit(check);
            Future<Integer> second = executor.submit(check);
            start.countDown();

            int firstCount = first.get(30, TimeUnit.SECONDS);
            int secondCount = second.get(30, TimeUnit.SECONDS);

            List<String> duplicates = jdbcTemplate.queryForList("""
                    SELECT type || ' ' || coalesce(product_id, purchase_order_id) FROM notifications
                    WHERE NOT is_read
                    GROUP BY type, product_id, purchase_order_id HAVING count(*) > 1
                    """, String.class);
            assertThat(duplicates).isEmpty();
            Integer createdRows = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM notifications WHERE id > ?", Integer.class, lastIdBefore);
            assertThat(createdRows).isEqualTo(firstCount + secondCount);
            // Seed : au moins une rupture et un retard, signalés par une seule des deux vérifications
            assertThat(List.of(firstCount, secondCount)).containsOnlyOnce(0);
        } finally {
            executor.shutdownNow();
            jdbcTemplate.update("DELETE FROM notifications WHERE id > ?", lastIdBefore);
        }
    }
}
