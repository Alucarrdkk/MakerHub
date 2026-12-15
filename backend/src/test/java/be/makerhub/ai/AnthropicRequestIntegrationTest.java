package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.anthropic.autoconfigure.AnthropicChatProperties;
import org.springframework.ai.model.anthropic.autoconfigure.AnthropicConnectionProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Ce qui partirait RÉELLEMENT vers Claude : le vrai AnthropicChatModel, construit avec la configuration de
 * l'application (application.yaml + propriétés de test), dont le client HTTP est branché sur un faux serveur
 * en mémoire (FakeAnthropicApi). Aucune connexion réseau, aucune vraie clé.
 *
 * Vérifie le corps JSON des requêtes (modèle, max_tokens, aucun paramètre refusé par claude-opus-5-5, outils,
 * consignes, résultat d'outil) et le traitement des vraies réponses de Claude (refus, réponse coupée, réflexion).
 */
class AnthropicRequestIntegrationTest extends AiIntegrationTest {

    @Autowired
    private AnthropicChatProperties chatProperties;
    @Autowired
    private AnthropicConnectionProperties connectionProperties;
    @Autowired
    private JsonMapper jsonMapper;

    private FakeAnthropicApi api;

    /** Le ChatModel simulé du contexte délègue à un vrai AnthropicChatModel relié au faux serveur. */
    @BeforeEach
    void plugRealAnthropicModelOnFakeServer() {
        api = new FakeAnthropicApi();
        AnthropicChatOptions.Builder options = chatProperties.toOptions().mutate();
        // Mêmes réglages de connexion que l'autoconfiguration de Spring AI
        options.apiKey(connectionProperties.getApiKey());
        options.timeout(connectionProperties.getTimeout());
        options.maxRetries(connectionProperties.getMaxRetries());
        AnthropicChatModel claude = AnthropicChatModel.builder()
                .options(options.build())
                .httpClientBuilderCustomizer(httpClient -> httpClient.interceptor(api))
                .build();
        when(anthropicChatModel.getOptions()).thenAnswer(invocation -> claude.getOptions());
        when(anthropicChatModel.call(any(Prompt.class)))
                .thenAnswer(invocation -> claude.call(invocation.<Prompt>getArgument(0)));
    }

    // ---------- Configuration ----------

    /** Configuration effective : modèle et budget de jetons fixés ; rien de ce que claude-opus-5-5 refuse. */
    @Test
    void configuration_setsModelAndMaxTokensAndNoForbiddenParameter() {
        assertThat(chatProperties.getModel()).isEqualTo("claude-opus-5-5");
        assertThat(chatProperties.getMaxTokens()).isEqualTo(8192);
        assertThat(chatProperties.getTemperature()).isNull();
        assertThat(chatProperties.getTopP()).isNull();
        assertThat(chatProperties.getTopK()).isNull();
        assertThat(chatProperties.getToolChoice()).isNull();
        assertThat(chatProperties.getDisableParallelToolUse()).isNull();
        assertThat(connectionProperties.getTimeout()).isEqualTo(Duration.ofSeconds(60));
        assertThat(connectionProperties.getMaxRetries()).isEqualTo(1);
    }

    // ---------- Requêtes envoyées ----------

    @Test
    void chat_sendsConfiguredModelAndMaxTokensWithoutForbiddenParameters() throws Exception {
        api.thenText("Bonjour Marc.", "end_turn");

        chat("Bonjour").andExpect(status().isOk()).andExpect(jsonPath("$.reply").value("Bonjour Marc."));

        JsonNode request = request(0);
        assertThat(request.get("model").asString()).isEqualTo("claude-opus-5-5");
        assertThat(request.get("max_tokens").asInt()).isEqualTo(8192);
        assertThat(fieldNames(request)).doesNotContain("temperature", "top_p", "top_k", "tool_choice");
        // La clé (fausse) part dans l'en-tête attendu par Anthropic, jamais dans le corps
        assertThat(api.requests().getFirst().header("x-api-key")).isEqualTo("test-key");
        assertThat(api.requestBodies().getFirst()).doesNotContain("test-key");
    }

    @Test
    void chat_sendsFrenchInstructionsTheNineToolsAndEndsWithTheQuestion() throws Exception {
        api.thenText("ok", "end_turn");

        chat("Quels produits dois-je commander ?").andExpect(status().isOk());

        JsonNode request = request(0);
        assertThat(request.get("system").toString()).contains("RÈGLES ABSOLUES", "Marc Magasinier");
        List<String> toolNames = new ArrayList<>();
        request.get("tools").forEach(tool -> toolNames.add(tool.get("name").asString()));
        assertThat(toolNames).containsExactlyInAnyOrder("getStockOverview", "findProducts", "findSuppliers",
                "getProductsToOrder", "getProductDetail", "getRecentMovements", "getOpenOrders", "getOrderDetail",
                "prepareDraftOrder");
        JsonNode lastMessage = request.get("messages").get(request.get("messages").size() - 1);
        assertThat(lastMessage.get("role").asString()).isEqualTo("user");
        assertThat(lastMessage.toString()).contains("Quels produits dois-je commander ?");
    }

    /** Boucle d'outils réelle avec Claude : l'outil est exécuté et son résultat renvoyé en tool_result. */
    @Test
    void chat_withToolUse_sendsTheToolResultBackToClaude() throws Exception {
        api.thenToolUse("toolu_01", "getStockOverview", "{}")
                .thenText("Deux produits sont en rupture.", "end_turn");

        chat("Comment va le stock ?").andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Deux produits sont en rupture."))
                .andExpect(jsonPath("$.sources[0]").value("Vue d'ensemble du stock"));

        assertThat(api.requestBodies()).hasSize(2);
        String second = api.requestBodies().get(1);
        assertThat(second).contains("\"tool_use_id\":\"toolu_01\"", "outOfStock", "lateDeliveries");
        JsonNode secondRequest = request(1);
        assertThat(secondRequest.get("model").asString()).isEqualTo("claude-opus-5-5");
        assertThat(fieldNames(secondRequest)).doesNotContain("temperature", "top_p", "top_k", "tool_choice");
    }

    // ---------- Réponses de Claude ----------

    @Test
    void chat_whenClaudeRefusesWithText_returns422() throws Exception {
        api.thenText("Je ne peux pas aider avec cela.", "refusal");

        chat("Question hors sujet").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(AiFailure.REFUSED.getMessage()));
    }

    /**
     * Un refus de Claude peut arriver sans aucun bloc de texte : c'est toujours un refus (422), pas une panne.
     * AnthropicChatModel 2.0.1 renvoie alors une ChatResponse SANS génération (raison de fin perdue) ;
     * AiClient traite toute réponse sans aucune génération comme un refus (une vraie panne lève une exception).
     */
    @Test
    void chat_whenClaudeRefusesWithoutAnyContent_returns422() throws Exception {
        api.thenRespond(FakeAnthropicApi.message("[]", "refusal"));

        chat("Question hors sujet").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(AiFailure.REFUSED.getMessage()));
    }

    @Test
    void chat_whenClaudeHitsMaxTokens_returnsTheTextMarkedTruncated() throws Exception {
        api.thenText("Voici la liste : ...", "max_tokens");

        chat("Liste tout").andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Voici la liste : ..."))
                .andExpect(jsonPath("$.truncated").value(true));
    }

    /** La réflexion de Claude (bloc « thinking » signé) n'apparaît jamais dans la réponse. */
    @Test
    void chat_neverShowsClaudeThinking() throws Exception {
        api.thenRespond(FakeAnthropicApi.message("""
                [{"type":"thinking","thinking":"RÉFLEXION-INTERNE","signature":"sig-abc"},
                 {"type":"text","text":"Réponse finale."}]""", "end_turn"));

        String body = chat("Bonjour").andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Réponse finale."))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("RÉFLEXION-INTERNE");
    }

    // ---------- Outils ----------

    private ResultActions chat(String question) throws Exception {
        return mockMvc.perform(post("/api/assistant/chat")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(Map.of("message", question))));
    }

    private JsonNode request(int index) {
        return jsonMapper.readTree(api.requestBodies().get(index));
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.propertyNames().forEach(names::add);
        return names;
    }
}
