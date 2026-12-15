package be.makerhub.ai.usage;

import static be.makerhub.ai.ScriptedChatModel.text;
import static be.makerhub.ai.ScriptedChatModel.withUsage;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import be.makerhub.ai.AiCost;
import be.makerhub.ai.AiFeature;
import be.makerhub.ai.AiIntegrationTest;
import be.makerhub.ai.AiProvider;
import be.makerhub.ai.AiProviderStatus;

/**
 * Suivi du coût de l'IA, sur une vraie base et avec un modèle simulé : chaque appel est enregistré, et seul le
 * responsable en consulte les totaux. Prix de claude-opus-5-5 dans application.yaml : 4 $ / 20 $ par million.
 */
class AiUsageIntegrationTest extends AiIntegrationTest {

    private static final String SUMMARY_URL = "/api/ai-usage/summary";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AiUsageService aiUsageService;

    @Autowired
    private Clock clock;

    private String storekeeper;
    private String responsible;

    @BeforeEach
    void logInWithoutAnyUsage() throws Exception {
        storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        // Les lignes laissées par un test sans rollback fausseraient les totaux ; annulé avec la transaction du test
        jdbcTemplate.update("DELETE FROM ai_usage");
    }

    @Test
    void summary_withoutToken_returns401() throws Exception {
        mockMvc.perform(get(SUMMARY_URL)).andExpect(status().isUnauthorized());
    }

    @Test
    void summary_byStorekeeper_returns403() throws Exception {
        summary(storekeeper).andExpect(status().isForbidden());
    }

    @Test
    void summary_withoutAnyCall_returnsZeros() throws Exception {
        summary(responsible).andExpect(status().isOk())
                .andExpect(jsonPath("$.currentMonth.callCount").value(0))
                .andExpect(jsonPath("$.currentMonth.unknownCostCallCount").value(0))
                .andExpect(jsonPath("$.currentMonth.estimatedCostUsd").value(0))
                .andExpect(jsonPath("$.allTime.estimatedCostUsd").value(0));
    }

    /** Une question et un rapport : chacun est enregistré et compté dans sa part. */
    @Test
    void assistantAndReportCalls_areRecordedAndAddedUp() throws Exception {
        model.thenRespond(withUsage(text("Tout va bien."), 1000, 100, 1100));
        model.thenRespond(withUsage(text("## Résumé"), 2000, 500, 2500));

        mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"message": "Comment va le stock ?"}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/weekly-reports/generate").header(HttpHeaders.AUTHORIZATION, responsible))
                .andExpect(status().isOk());

        summary(responsible).andExpect(status().isOk())
                .andExpect(jsonPath("$.currentMonth.callCount").value(2))
                .andExpect(jsonPath("$.currentMonth.assistantCostUsd").value(0.006))
                .andExpect(jsonPath("$.currentMonth.weeklyReportCostUsd").value(0.018))
                .andExpect(jsonPath("$.currentMonth.estimatedCostUsd").value(0.024));
        Map<String, Object> question = jdbcTemplate.queryForMap("""
                SELECT u.username, a.ai_provider, a.ai_model, a.input_tokens, a.output_tokens, a.outcome
                FROM ai_usage a JOIN users u ON u.id = a.user_id WHERE a.feature = 'ASSISTANT'
                """);
        assertThat(question).containsEntry("username", "magasinier").containsEntry("ai_provider", "anthropic")
                .containsEntry("ai_model", "claude-opus-5-5").containsEntry("input_tokens", 1000)
                .containsEntry("output_tokens", 100).containsEntry("outcome", "OK");
    }

    /** Échec du fournisseur : l'appel compte, mais son coût est inconnu et n'est pas présenté comme nul. */
    @Test
    void failedCall_isCountedWithAnUnknownCost() throws Exception {
        model.thenFail(new IllegalStateException("panne"));

        mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, storekeeper)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"message": "Comment va le stock ?"}
                                """))
                .andExpect(status().isBadGateway());

        summary(responsible)
                .andExpect(jsonPath("$.currentMonth.callCount").value(1))
                .andExpect(jsonPath("$.currentMonth.unknownCostCallCount").value(1))
                .andExpect(jsonPath("$.currentMonth.estimatedCostUsd").value(0));
    }

    /** Rapport planifié (aucun auteur) ou compte supprimé pendant l'appel : la dépense est conservée, sans auteur. */
    @Test
    void record_withoutExistingAuthor_keepsTheCost() throws Exception {
        AiProviderStatus claude = new AiProviderStatus(AiProvider.ANTHROPIC, "claude-opus-5-5", true);
        AiCost cost = new AiCost(1000, 100, new BigDecimal("0.006000"));

        aiUsageService.record(AiFeature.WEEKLY_REPORT, null, claude, cost, "OK");
        aiUsageService.record(AiFeature.ASSISTANT, "compte-supprime", claude, cost, "OK");

        summary(responsible).andExpect(jsonPath("$.currentMonth.estimatedCostUsd").value(0.012));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM ai_usage WHERE user_id IS NULL", Integer.class))
                .isEqualTo(2);
    }

    /** Les mois commencent à minuit dans le fuseau de l'atelier, et le total remonte au premier appel. */
    @Test
    void summary_separatesTheMonths() throws Exception {
        YearMonth month = YearMonth.now(clock);
        Instant monthStart = month.atDay(1).atStartOfDay(clock.getZone()).toInstant();
        Instant previousMonthStart = month.minusMonths(1).atDay(1).atStartOfDay(clock.getZone()).toInstant();
        insertUsage(monthStart, "1.00");
        insertUsage(monthStart.minusSeconds(1), "0.20");
        insertUsage(previousMonthStart, "0.30");
        insertUsage(previousMonthStart.minusSeconds(1), "0.04");

        summary(responsible)
                .andExpect(jsonPath("$.currentMonth.estimatedCostUsd").value(1.0))
                .andExpect(jsonPath("$.previousMonth.estimatedCostUsd").value(0.5))
                .andExpect(jsonPath("$.previousMonth.callCount").value(2))
                .andExpect(jsonPath("$.allTime.estimatedCostUsd").value(1.54))
                .andExpect(jsonPath("$.allTime.callCount").value(4));
    }

    private ResultActions summary(String bearer) throws Exception {
        return mockMvc.perform(get(SUMMARY_URL).header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private void insertUsage(Instant createdAt, String cost) {
        jdbcTemplate.update("""
                INSERT INTO ai_usage (created_at, feature, ai_provider, ai_model, estimated_cost_usd, outcome)
                VALUES (?, 'ASSISTANT', 'anthropic', 'claude-opus-5-5', ?, 'OK')
                """, Timestamp.from(createdAt), new BigDecimal(cost));
    }
}
