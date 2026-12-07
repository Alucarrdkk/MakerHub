package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Fournisseur d'IA choisi par le responsable dans les paramètres, avec deux fournisseurs configurés (fausses clés,
 * aucun réseau) : le choix change le fournisseur effectif, que montrent GET /api/settings et
 * GET /api/assistant/status ; le magasinier ne peut pas le changer.
 * Les réponses de l'assistant et les rapports qui suivent ce choix sont testés dans AssistantChatIntegrationTest
 * et WeeklyReportIntegrationTest.
 */
@ExtendWith(OutputCaptureExtension.class)
class AiProviderSettingIntegrationTest extends AiIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    private String storekeeper;
    private String responsible;

    @BeforeEach
    void logIn() throws Exception {
        storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
    }

    /** Aucun choix enregistré (colonne NULL) : le fournisseur effectif est celui de AI_PROVIDER. */
    @Test
    void withoutChoice_theEffectiveProviderIsTheConfiguredDefault() throws Exception {
        settings(storekeeper).andExpect(jsonPath("$.aiProvider").value("anthropic"));
        assistantStatus().andExpect(jsonPath("$.provider").value("anthropic"));
    }

    @Test
    void update_byResponsible_changesTheEffectiveProviderEverywhere(CapturedOutput output) throws Exception {
        update(responsible, "google-genai")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiProvider").value("google-genai"))
                .andExpect(jsonPath("$.updatedByName").value("Rita Responsable"));

        settings(storekeeper).andExpect(jsonPath("$.aiProvider").value("google-genai"));
        assistantStatus()
                .andExpect(jsonPath("$.provider").value("google-genai"))
                .andExpect(jsonPath("$.model").value("gemini-3.5-flash"));
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("SELECT ai_provider FROM app_settings WHERE id = 1", String.class))
                .isEqualTo("google-genai");
        // Le journal des modifications cite le changement de fournisseur
        assertThat(output).contains("aiProvider anthropic → google-genai");
        // Changer de réglage n'appelle aucun modèle
        assertThat(model.callCount()).isZero();
        assertThat(gemini.callCount()).isZero();
    }

    /** Choisir explicitement le fournisseur par défaut l'enregistre : il ne dépend plus de AI_PROVIDER. */
    @Test
    void update_withTheDefaultProvider_storesTheChoice() throws Exception {
        update(responsible, "anthropic").andExpect(status().isOk())
                .andExpect(jsonPath("$.aiProvider").value("anthropic"));

        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("SELECT ai_provider FROM app_settings WHERE id = 1", String.class))
                .isEqualTo("anthropic");
    }

    @Test
    void update_byStorekeeper_returns403AndKeepsTheProvider() throws Exception {
        update(storekeeper, "google-genai").andExpect(status().isForbidden());

        settings(storekeeper).andExpect(jsonPath("$.aiProvider").value("anthropic"));
        assistantStatus().andExpect(jsonPath("$.provider").value("anthropic"));
    }

    private ResultActions update(String bearer, String aiProvider) throws Exception {
        return mockMvc.perform(put("/api/settings").header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"approvalThreshold": 500, "orderMarginDays": 7, "coverageDays": 14,
                         "unusualConsumptionRatio": 1.50, "aiProvider": "%s"}
                        """.formatted(aiProvider)));
    }

    private ResultActions settings(String bearer) throws Exception {
        return mockMvc.perform(get("/api/settings").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
    }

    private ResultActions assistantStatus() throws Exception {
        return mockMvc.perform(get("/api/assistant/status").header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk());
    }
}
