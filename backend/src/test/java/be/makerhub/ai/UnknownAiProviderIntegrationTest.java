package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import be.makerhub.IntegrationTest;

/**
 * AI_PROVIDER inconnu (ex. « openai ») : Spring AI ne crée aucun modèle. L'application doit quand même démarrer
 * et l'assistant se déclarer « non configuré », même si une clé Anthropic est présente.
 */
@TestPropertySource(properties = {"spring.ai.model.chat=openai", "spring.ai.anthropic.api-key=test-key"})
class UnknownAiProviderIntegrationTest extends IntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void unknownProvider_startsWithoutModelAndAnswersNotConfigured() throws Exception {
        assertThat(context.getBeanNamesForType(ChatModel.class)).isEmpty();
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/assistant/status").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.provider").value("openai"))
                .andExpect(jsonPath("$.model").value(""));
        mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\": \"Bonjour\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(AiFailure.NOT_CONFIGURED.getMessage()));
        mockMvc.perform(post("/api/weekly-reports/generate").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isServiceUnavailable());
    }
}
