package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import be.makerhub.IntegrationTest;

/**
 * AI_PROVIDER inconnu (ex. « openai ») et une seule clé (Gemini), avec les VRAIS modèles de Spring AI :
 * - l'application démarre avec les deux modèles, sans le ChatClient.Builder (unique) de Spring AI ;
 * - Gemini, seul configuré, devient le fournisseur effectif (état de l'assistant et paramètres) ;
 * - le responsable ne peut choisir ni Claude, sans clé, ni la valeur inconnue de AI_PROVIDER (400).
 * Aucun test n'appelle Gemini ici : sa clé est fausse et le modèle n'est pas simulé.
 */
@TestPropertySource(properties = {"app.ai.default-provider=openai", "spring.ai.google.genai.api-key=test-key"})
class UnknownAiProviderIntegrationTest extends IntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void context_createsBothModelsAndNoSharedChatClientBuilder() {
        assertThat(context.getBeanNamesForType(ChatModel.class)).hasSize(2);
        assertThat(context.getBeanNamesForType(ChatClient.Builder.class)).isEmpty();
    }

    @Test
    void unknownDefault_fallsBackToTheOnlyConfiguredProvider() throws Exception {
        mockMvc.perform(get("/api/assistant/status").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.provider").value("google-genai"))
                .andExpect(jsonPath("$.model").value("gemini-3.5-flash"))
                .andExpect(jsonPath("$.providers[0].id").value("anthropic"))
                .andExpect(jsonPath("$.providers[0].configured").value(false))
                .andExpect(jsonPath("$.providers[1].id").value("google-genai"))
                .andExpect(jsonPath("$.providers[1].configured").value(true));
        mockMvc.perform(get("/api/settings").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(jsonPath("$.aiProvider").value("google-genai"));
    }

    @Test
    void choosingClaudeWithoutKey_returns400NamingIt() throws Exception {
        chooseAiProvider("anthropic")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Données invalides"))
                .andExpect(jsonPath("$.fieldErrors.aiProvider").value(
                        "Claude n'est pas disponible : sa clé API n'est pas installée. "
                        + "Demandez à l'administrateur de l'installation d'ajouter ANTHROPIC_API_KEY "
                        + "dans la configuration du serveur, puis de redémarrer l'application."));
    }

    /** La valeur brute de AI_PROVIDER n'est pas acceptée : le fournisseur effectif est Gemini, pas « openai ». */
    @Test
    void choosingTheUnknownDefault_returns400() throws Exception {
        chooseAiProvider("openai")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.aiProvider").value(
                        "Fournisseur d'IA inconnu : valeurs possibles anthropic (Claude) ou google-genai (Gemini)."));
    }

    private ResultActions chooseAiProvider(String providerId) throws Exception {
        return mockMvc.perform(put("/api/settings")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"approvalThreshold": 500, "orderMarginDays": 7, "coverageDays": 14,
                         "unusualConsumptionRatio": 1.50, "aiProvider": "%s"}
                        """.formatted(providerId)));
    }

    private String bearer() throws Exception {
        return bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
    }
}
