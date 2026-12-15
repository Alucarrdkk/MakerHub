package be.makerhub.ai;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import be.makerhub.IntegrationTest;

/**
 * Socle des tests d'intégration avec une IA « configurée », sans clé réelle ni réseau :
 * - de fausses clés rendent Claude ET Gemini configurés (AiStatus) ; Claude reste le fournisseur par défaut ;
 * - les deux ChatModel de Spring AI sont remplacés par des beans simulés, branchés chacun sur un ScriptedChatModel :
 *   le reste de la chaîne est le vrai (ChatClient construit par AiConfig, ToolCallingAdvisor et ses limites,
 *   outils, services, base).
 *
 * Toutes les classes qui en héritent partagent le même contexte Spring (et la même base de test).
 */
@TestPropertySource(properties = {"spring.ai.anthropic.api-key=test-key", "spring.ai.google.genai.api-key=test-key"})
public abstract class AiIntegrationTest extends IntegrationTest {

    @MockitoBean
    protected AnthropicChatModel anthropicChatModel;

    @MockitoBean
    protected GoogleGenAiChatModel googleGenAiChatModel;

    /** Script de Claude (fournisseur par défaut) pour le test en cours ; vide au départ (tout appel imprévu échoue). */
    protected ScriptedChatModel model;

    /** Script de Gemini, appelé seulement quand le responsable l'a choisi dans les paramètres. */
    protected ScriptedChatModel gemini;

    @BeforeEach
    void installScriptedModels() {
        model = ScriptedChatModel.install(anthropicChatModel, () -> AnthropicChatOptions.builder().build());
        gemini = ScriptedChatModel.install(googleGenAiChatModel, () -> GoogleGenAiChatOptions.builder().build());
    }

    /**
     * Le responsable choisit le fournisseur d'IA dans les paramètres (autres valeurs : celles d'origine).
     * Annulé avec la transaction du test, comme toute écriture.
     */
    protected void chooseAiProvider(String providerId) throws Exception {
        mockMvc.perform(put("/api/settings")
                        .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"approvalThreshold": 500, "orderMarginDays": 7, "coverageDays": 14,
                                 "unusualConsumptionRatio": 1.50, "aiProvider": "%s"}
                                """.formatted(providerId)))
                .andExpect(status().isOk());
    }
}
