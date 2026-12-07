package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import be.makerhub.IntegrationTest;

/**
 * Ligne « GEMINI_API_KEY= » laissée vide dans .env (lu comme propriétés : la clé vaut "", pas « not-set ») :
 * le client Google de Spring AI refuserait de démarrer et bloquerait toute l'application. Avec le client fourni
 * par AiConfig, l'application démarre (avec les VRAIS modèles) et Gemini est simplement « non configuré ».
 * Une fausse clé Claude rend l'IA configurée, sans qu'aucun test ici n'appelle un modèle (aucun réseau).
 */
@TestPropertySource(properties = {"spring.ai.google.genai.api-key=", "spring.ai.anthropic.api-key=test-key"})
class EmptyGeminiKeyIntegrationTest extends IntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void context_startsWithTheGeminiModel() {
        assertThat(context.getBeanNamesForType(GoogleGenAiChatModel.class)).hasSize(1);
    }

    @Test
    void status_showsGeminiNotConfigured() throws Exception {
        mockMvc.perform(get("/api/assistant/status").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.provider").value("anthropic"))
                .andExpect(jsonPath("$.providers[1].id").value("google-genai"))
                .andExpect(jsonPath("$.providers[1].configured").value(false));
    }

    /** Gemini sans clé ne peut pas être choisi par le responsable : 400 sous le champ, en nommant sa clé. */
    @Test
    void choosingGemini_returns400NamingItsKey() throws Exception {
        mockMvc.perform(put("/api/settings")
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"approvalThreshold": 500, "orderMarginDays": 7, "coverageDays": 14,
                                 "unusualConsumptionRatio": 1.50, "aiProvider": "google-genai"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.aiProvider").value(
                        "Gemini n'est pas disponible : sa clé API n'est pas installée. "
                        + "Demandez à l'administrateur de l'installation d'ajouter GEMINI_API_KEY "
                        + "dans la configuration du serveur, puis de redémarrer l'application."));
    }

    /**
     * Gemini choisi avant que sa clé soit retirée du serveur : Claude répond à sa place, et la réponse le signale
     * (avertissement de la page Paramètres) au lieu de remplacer le fournisseur en silence.
     */
    @Test
    void choiceWithoutKey_isReplacedAndReported() throws Exception {
        // Annulé à la fin du test (rollback de IntegrationTest)
        jdbcTemplate.update("UPDATE app_settings SET ai_provider = 'google-genai' WHERE id = 1");

        mockMvc.perform(get("/api/settings").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiProvider").value("anthropic"))
                .andExpect(jsonPath("$.unavailableAiChoice").value("google-genai"));
    }

    private String bearer() throws Exception {
        return bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
    }
}
