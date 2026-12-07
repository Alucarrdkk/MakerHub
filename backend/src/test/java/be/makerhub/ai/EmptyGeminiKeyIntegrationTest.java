package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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

    @Test
    void chat_withGemini_returns503NamingIt() throws Exception {
        mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\": \"Bonjour\", \"provider\": \"google-genai\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Gemini n'est pas configuré : clé API absente "
                        + "(GEMINI_API_KEY dans le fichier .env). Choisissez un autre fournisseur."));
    }

    private String bearer() throws Exception {
        return bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
    }
}
