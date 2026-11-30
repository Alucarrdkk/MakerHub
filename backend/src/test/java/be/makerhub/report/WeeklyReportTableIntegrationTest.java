package be.makerhub.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import be.makerhub.IntegrationTest;

/**
 * Contraintes SQL de la table weekly_reports (migration V7), testées directement en SQL sur le vrai PostgreSQL :
 * elles protègent la base même si l'application avait un défaut. Une violation par test (une erreur SQL
 * interrompt la transaction de test).
 */
class WeeklyReportTableIntegrationTest extends IntegrationTest {

    private static final LocalDate MONDAY = LocalDate.of(2020, 1, 13);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void validScheduledReport_isAccepted() {
        insert(MONDAY, "Rapport", "SCHEDULED", null);

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM weekly_reports WHERE week_start = ?",
                Integer.class, MONDAY)).isEqualTo(1);
    }

    /** Une seule ligne par semaine : deux générations simultanées ne peuvent jamais créer de doublon. */
    @Test
    void secondReportForTheSameWeek_isRefused() {
        insert(MONDAY, "Premier", "SCHEDULED", null);

        assertViolates("uq_weekly_reports_week_start", () -> insert(MONDAY, "Second", "SCHEDULED", null));
    }

    @Test
    void weekStartNotOnAMonday_isRefused() {
        assertViolates("ck_weekly_reports_week_start_monday",
                () -> insert(MONDAY.plusDays(1), "Rapport", "SCHEDULED", null));
    }

    @Test
    void weekStartOnASunday_isRefused() {
        assertViolates("ck_weekly_reports_week_start_monday",
                () -> insert(MONDAY.minusDays(1), "Rapport", "SCHEDULED", null));
    }

    @Test
    void emptyContent_isRefused() {
        assertViolates("ck_weekly_reports_content_length", () -> insert(MONDAY, "", "SCHEDULED", null));
    }

    @Test
    void contentLongerThan20000Characters_isRefused() {
        assertViolates("ck_weekly_reports_content_length",
                () -> insert(MONDAY, "x".repeat(20_001), "SCHEDULED", null));
    }

    @Test
    void contentOfExactly20000Characters_isAccepted() {
        insert(MONDAY, "x".repeat(20_000), "SCHEDULED", null);
    }

    @Test
    void unknownGenerationMode_isRefused() {
        assertViolates("ck_weekly_reports_generation_mode", () -> insert(MONDAY, "Rapport", "AUTO", null));
    }

    /** Un rapport automatique n'a jamais d'auteur. */
    @Test
    void scheduledReportWithAnAuthor_isRefused() {
        long author = userId("magasinier");

        assertViolates("ck_weekly_reports_generated_by", () -> insert(MONDAY, "Rapport", "SCHEDULED", author));
    }

    /** Supprimer le compte de l'auteur garde le rapport, sans auteur (ON DELETE SET NULL). */
    @Test
    void deletingTheAuthor_keepsTheReportWithoutAuthor() {
        jdbcTemplate.update("INSERT INTO users (username, password_hash, full_name, role) "
                + "VALUES ('auteur.temporaire', 'x', 'Auteur Temporaire', 'MAGASINIER')");
        long author = userId("auteur.temporaire");
        insert(MONDAY, "Rapport", "MANUAL", author);

        jdbcTemplate.update("DELETE FROM users WHERE id = ?", author);

        assertThat(jdbcTemplate.queryForObject("SELECT generated_by FROM weekly_reports WHERE week_start = ?",
                Long.class, MONDAY)).isNull();
    }

    private void insert(LocalDate weekStart, String content, String mode, Long author) {
        jdbcTemplate.update("""
                INSERT INTO weekly_reports (week_start, content, generation_mode, generated_by, ai_provider, ai_model)
                VALUES (?, ?, ?, ?, 'anthropic', 'claude-opus-5-5')""", weekStart, content, mode, author);
    }

    private long userId(String username) {
        return jdbcTemplate.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
    }

    private static void assertViolates(String constraint, Runnable insert) {
        assertThatThrownBy(insert::run)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }
}
