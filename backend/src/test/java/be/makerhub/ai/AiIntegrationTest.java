package be.makerhub.ai;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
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

    /** Script de Gemini, appelé seulement quand la question le choisit. */
    protected ScriptedChatModel gemini;

    @BeforeEach
    void installScriptedModels() {
        model = ScriptedChatModel.install(anthropicChatModel, () -> AnthropicChatOptions.builder().build());
        gemini = ScriptedChatModel.install(googleGenAiChatModel, () -> GoogleGenAiChatOptions.builder().build());
    }
}
