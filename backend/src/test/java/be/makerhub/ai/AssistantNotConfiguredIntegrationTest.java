package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import be.makerhub.IntegrationTest;
import be.makerhub.report.WeeklyReportScheduler;

/**
 * Sans clé API (configuration des tests : « not-set »), toute l'application fonctionne, seule l'IA répond
 * « non configurée » (503), sans aucun appel au modèle. Contexte de test par défaut.
 */
class AssistantNotConfiguredIntegrationTest extends IntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WeeklyReportScheduler weeklyReportScheduler;

    @Test
    void status_withoutKey_isNotConfiguredButShowsProviderAndModel() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/assistant/status").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.provider").value("anthropic"))
                .andExpect(jsonPath("$.model").value("claude-opus-5-5"))
                .andExpect(jsonPath("$.providers[0].id").value("anthropic"))
                .andExpect(jsonPath("$.providers[0].configured").value(false))
                .andExpect(jsonPath("$.providers[1].id").value("google-genai"))
                .andExpect(jsonPath("$.providers[1].model").value("gemini-3.5-flash"))
                .andExpect(jsonPath("$.providers[1].configured").value(false));
    }

    /** Aucune clé : un ancien client qui envoie encore « provider » est traité comme les autres (503 général). */
    @Test
    void chat_withAProviderFieldButNoKeyAtAll_returns503() throws Exception {
        mockMvc.perform(post("/api/assistant/chat")
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\": \"Bonjour\", \"provider\": \"google-genai\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(AiFailure.NOT_CONFIGURED.getMessage()));
    }

    @Test
    void status_isAvailableToTheResponsibleToo() throws Exception {
        mockMvc.perform(get("/api/assistant/status")
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false));
    }

    @Test
    void chat_withoutKey_returns503WithTheFrenchMessage() throws Exception {
        mockMvc.perform(post("/api/assistant/chat")
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\": \"Comment va le stock ?\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value(AiFailure.NOT_CONFIGURED.getMessage()));
    }

    @Test
    void generateReport_withoutKey_returns503AndCreatesNoReport() throws Exception {
        mockMvc.perform(post("/api/weekly-reports/generate")
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(AiFailure.NOT_CONFIGURED.getMessage()));

        assertThat(reportCount()).isZero();
    }

    /** La tâche du lundi, sans IA configurée, ne crée rien et ne lève rien. */
    @Test
    void scheduledGeneration_withoutKey_createsNothing() {
        weeklyReportScheduler.generateWeeklyReport();

        assertThat(reportCount()).isZero();
    }

    /** Sans clé, la liste des rapports reste consultable (vide : le seed n'en contient pas). */
    @Test
    void reportList_withoutKey_isStillAvailable() throws Exception {
        mockMvc.perform(get("/api/weekly-reports")
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    private int reportCount() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM weekly_reports", Integer.class);
    }
}
