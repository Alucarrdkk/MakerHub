package be.makerhub.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.ArrayList;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.ai.AiIntegrationTest;
import be.makerhub.ai.ScriptedChatModel;
import be.makerhub.report.dto.WeeklyReportDetail;

/**
 * Deux générations simultanées du rapport de la même semaine (deux clics, ou la tâche du lundi pendant un clic).
 *
 * Exécuté HORS de la transaction de test (NOT_SUPPORTED) : chaque génération doit avoir ses propres transactions,
 * comme en production. Les lignes sont donc réellement enregistrées, et supprimées dans le bloc finally.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WeeklyReportConcurrencyIntegrationTest extends AiIntegrationTest {

    @Autowired
    private WeeklyReportService weeklyReportService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private Clock clock;

    /**
     * Les deux générations attendent l'une l'autre DANS l'appel au modèle (loquet), puis enregistrent en même
     * temps. Invariant : une seule ligne pour la semaine ; chaque génération réussit (elle a remplacé le rapport de
     * l'autre) ou échoue sur la contrainte unique (DataIntegrityViolationException, traduite en 409).
     */
    @Test
    void simultaneousGenerations_neverCreateTwoReportsForTheSameWeek() throws Exception {
        ReportWeek week = ReportWeek.lastCompleted(clock);
        CountDownLatch bothInModel = new CountDownLatch(2);
        for (String text : List.of("Version A", "Version B")) {
            model.thenAnswer(prompt -> {
                bothInModel.countDown();
                awaitQuietly(bothInModel);
                return ScriptedChatModel.text(text);
            });
        }
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<WeeklyReportDetail> generation = () -> weeklyReportService.generate(GenerationMode.MANUAL, MAGASINIER);
            Future<WeeklyReportDetail> first = executor.submit(generation);
            Future<WeeklyReportDetail> second = executor.submit(generation);

            List<WeeklyReportDetail> successes = new ArrayList<>();
            for (Future<WeeklyReportDetail> future : List.of(first, second)) {
                try {
                    successes.add(future.get(30, TimeUnit.SECONDS));
                } catch (ExecutionException exception) {
                    assertThat(exception.getCause()).isInstanceOf(DataIntegrityViolationException.class);
                }
            }

            assertThat(model.callCount()).isEqualTo(2);
            assertThat(successes).isNotEmpty().allSatisfy(report -> assertThat(report.weekStart()).isEqualTo(week.start()));
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM weekly_reports WHERE week_start = ?",
                    Integer.class, week.start())).isEqualTo(1);
            // Le texte enregistré est celui de la dernière génération réussie
            String saved = jdbcTemplate.queryForObject("SELECT content FROM weekly_reports WHERE week_start = ?",
                    String.class, week.start());
            assertThat(saved).isIn("Version A", "Version B");
        } finally {
            executor.shutdownNow();
            jdbcTemplate.update("DELETE FROM weekly_reports WHERE week_start = ?", week.start());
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
