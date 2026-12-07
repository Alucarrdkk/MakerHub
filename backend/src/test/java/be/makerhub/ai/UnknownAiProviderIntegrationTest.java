package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

import be.makerhub.IntegrationTest;

/**
 * AI_PROVIDER inconnu (ex. « openai ») et une seule clé (Gemini), avec les VRAIS modèles de Spring AI :
 * - l'application démarre avec les deux modèles, sans le ChatClient.Builder (unique) de Spring AI ;
 * - Gemini, seul configuré, devient le fournisseur par défaut ;
 * - choisir Claude, sans clé, renvoie 503 en le nommant, sans aucun appel réseau.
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
    void status_unknownDefault_fallsBackToTheOnlyConfiguredProvider() throws Exception {
        mockMvc.perform(get("/api/assistant/status").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.provider").value("google-genai"))
                .andExpect(jsonPath("$.model").value("gemini-3.5-flash"))
                .andExpect(jsonPath("$.providers[0].id").value("anthropic"))
                .andExpect(jsonPath("$.providers[0].configured").value(false))
                .andExpect(jsonPath("$.providers[1].id").value("google-genai"))
                .andExpect(jsonPath("$.providers[1].configured").value(true));
    }

    @Test
    void chat_withProviderWithoutKey_returns503NamingIt() throws Exception {
        mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\": \"Bonjour\", \"provider\": \"anthropic\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Claude n'est pas configuré : clé API absente "
                        + "(ANTHROPIC_API_KEY dans le fichier .env). Choisissez un autre fournisseur."));
    }

    private String bearer() throws Exception {
        return bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
    }
}
