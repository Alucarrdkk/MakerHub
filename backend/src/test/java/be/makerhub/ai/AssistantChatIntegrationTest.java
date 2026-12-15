package be.makerhub.ai;

import static be.makerhub.ai.ScriptedChatModel.textWithFinishReason;
import static be.makerhub.ai.ScriptedChatModel.toolCall;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import be.makerhub.order.OrderProposalService;
import be.makerhub.order.ProposalPreview;
import be.makerhub.supplier.SupplierService;
import be.makerhub.supplier.dto.SupplierRequest;

/**
 * POST /api/assistant/chat de bout en bout, avec la VRAIE boucle d'outils de Spring AI (ChatClient,
 * ToolCallingAdvisor, limites d'appels, processeur d'erreurs) et un modèle scripté : aucune clé, aucun réseau.
 *
 * Données de démo : Filaments Benelux a toujours un produit à commander (TPU rouge en rupture).
 * Les attendus sont relus dans les services ou en base, jamais écrits en dur (ils dépendent du jour).
 */
@ExtendWith(OutputCaptureExtension.class)
class AssistantChatIntegrationTest extends AiIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private OrderProposalService orderProposalService;

    @Autowired
    private SupplierService supplierService;

    private String bearer;

    @BeforeEach
    void logIn() throws Exception {
        bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
    }

    // ---------- Coût estimé ----------

    /** Les prix de application.yaml (app.ai.pricing) sont bien lus : jetons et coût estimé dans la réponse. */
    @Test
    void chat_returnsTokensAndEstimatedCostFromTheConfiguredPrices() throws Exception {
        model.thenRespond(ScriptedChatModel.withUsage(ScriptedChatModel.text("Le stock va bien."),
                13_331, 876, 14_207));

        mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\": \"Comment va le stock ?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("claude-opus-5-5"))
                .andExpect(jsonPath("$.inputTokens").value(13_331))
                .andExpect(jsonPath("$.outputTokens").value(876))
                // 13 331 × 4 / 1 000 000 + 876 × 20 / 1 000 000
                .andExpect(jsonPath("$.estimatedCostUsd").value(0.070844));
    }

    // ---------- Accès ----------

    @Test
    void chatAndStatus_withoutToken_return401() throws Exception {
        mockMvc.perform(post("/api/assistant/chat").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\": \"Bonjour\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/assistant/status")).andExpect(status().isUnauthorized());
        assertThat(model.callCount()).isZero();
    }

    /** Deux clés, aucun choix du responsable : les deux fournisseurs sont proposés, Claude (AI_PROVIDER) répond. */
    @Test
    void status_withBothKeys_listsBothProvidersAndTheEffectiveOne() throws Exception {
        mockMvc.perform(get("/api/assistant/status").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.provider").value("anthropic"))
                .andExpect(jsonPath("$.model").value("claude-opus-5-5"))
                .andExpect(jsonPath("$.providers.length()").value(2))
                .andExpect(jsonPath("$.providers[0].id").value("anthropic"))
                .andExpect(jsonPath("$.providers[0].label").value("Claude"))
                .andExpect(jsonPath("$.providers[0].model").value("claude-opus-5-5"))
                .andExpect(jsonPath("$.providers[0].configured").value(true))
                .andExpect(jsonPath("$.providers[1].id").value("google-genai"))
                .andExpect(jsonPath("$.providers[1].label").value("Gemini"))
                .andExpect(jsonPath("$.providers[1].model").value("gemini-3.5-flash"))
                .andExpect(jsonPath("$.providers[1].configured").value(true));
    }

    // ---------- Fournisseur choisi par le responsable ----------

    /**
     * Le responsable choisit Gemini dans les paramètres : l'état de l'assistant l'affiche, et la question
     * suivante du magasinier est traitée par Gemini seul, avec les outils, sans redémarrer.
     */
    @Test
    void chat_afterTheResponsibleChoosesGemini_isAnsweredByGeminiOnly() throws Exception {
        gemini.thenReply("Réponse de Gemini");

        chooseAiProvider("google-genai");

        mockMvc.perform(get("/api/assistant/status").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.provider").value("google-genai"))
                .andExpect(jsonPath("$.model").value("gemini-3.5-flash"));
        chat(bearer, "Bonjour", List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Réponse de Gemini"))
                .andExpect(jsonPath("$.provider").value("google-genai"))
                .andExpect(jsonPath("$.model").value("gemini-3.5-flash"));

        assertThat(model.callCount()).isZero();
        // Même chaîne que pour Claude : les outils de l'assistant sont proposés à Gemini
        assertThat(((ToolCallingChatOptions) gemini.lastPrompt().getOptions()).getToolCallbacks()).hasSize(9);
    }

    /** Retour à Claude : la question suivante va de nouveau à Claude. */
    @Test
    void chat_followsEachChangeOfTheSetting() throws Exception {
        model.thenReply("Réponse de Claude");
        gemini.thenReply("Réponse de Gemini");

        chooseAiProvider("google-genai");
        chat(bearer, "Question 1", List.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("google-genai"));
        chooseAiProvider("anthropic");
        chat(bearer, "Question 2", List.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("anthropic"))
                .andExpect(jsonPath("$.model").value("claude-opus-5-5"));

        assertThat(model.callCount()).isEqualTo(1);
        assertThat(gemini.callCount()).isEqualTo(1);
    }

    /**
     * Le magasinier ne choisit plus le fournisseur : un ancien client qui envoie encore « provider » n'est pas
     * refusé (propriété ignorée), et c'est le fournisseur effectif qui répond, quelle que soit la valeur envoyée.
     */
    @Test
    void chat_withAProviderField_ignoresItAndUsesTheEffectiveProvider() throws Exception {
        model.thenReply("Réponse de Claude").thenReply("Réponse de Claude");

        chatWithProviderField("google-genai").andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("anthropic"));
        chatWithProviderField("openai").andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("anthropic"));

        assertThat(gemini.callCount()).isZero();
    }

    @Test
    void chat_isAllowedForBothRoles() throws Exception {
        model.thenReply("Bonjour Marc").thenReply("Bonjour Rita");

        chat(bearer, "Bonjour", List.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Bonjour Marc"));
        chat(bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD), "Bonjour", List.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Bonjour Rita"));
    }

    /** Réponse sans outil : texte, aucun brouillon, aucune source, réponse complète. */
    @Test
    void chat_withSimpleAnswer_returnsTheReplyAndEmptyLists() throws Exception {
        model.thenReply("### Stock\n- Tout va bien.");

        chat(bearer, "Comment va le stock ?", List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("### Stock\n- Tout va bien."))
                .andExpect(jsonPath("$.draftOrders").isEmpty())
                .andExpect(jsonPath("$.sources").isEmpty())
                .andExpect(jsonPath("$.truncated").value(false));
    }

    // ---------- Validation de la requête ----------

    @Test
    void chat_withBlankOrTooLongQuestion_returns400() throws Exception {
        chat(bearer, "   ", List.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.message").value("La question ne peut pas être vide"));
        chat(bearer, "x".repeat(2001), List.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.message").value("La question ne peut pas dépasser 2000 caractères"));
        mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(model.callCount()).isZero();
    }

    @Test
    void chat_withQuestionOfExactly2000Characters_isAccepted() throws Exception {
        model.thenReply("ok");

        chat(bearer, "x".repeat(2000), List.of()).andExpect(status().isOk());
    }

    @Test
    void chat_withMoreThanTenHistoryMessages_returns400() throws Exception {
        List<Map<String, Object>> eleven = IntStream.range(0, 11)
                .mapToObj(index -> message(index % 2 == 0 ? "USER" : "ASSISTANT", "Message " + index))
                .toList();

        chat(bearer, "Question", eleven).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.history").value("L'historique ne peut pas dépasser 10 messages"));
        assertThat(model.callCount()).isZero();
    }

    @Test
    void chat_withTenHistoryMessages_isAccepted() throws Exception {
        model.thenReply("ok");
        List<Map<String, Object>> ten = IntStream.range(0, 10)
                .mapToObj(index -> message(index % 2 == 0 ? "USER" : "ASSISTANT", "Message " + index))
                .toList();

        chat(bearer, "Question", ten).andExpect(status().isOk());
    }

    @Test
    void chat_withTooLongOrBlankHistoryMessage_returns400() throws Exception {
        chat(bearer, "Question", List.of(message("USER", "x".repeat(4001)), message("ASSISTANT", "R")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());
        chat(bearer, "Question", List.of(message("USER", " "), message("ASSISTANT", "R")))
                .andExpect(status().isBadRequest());
        assertThat(model.callCount()).isZero();
    }

    @Test
    void chat_withMissingOrUnknownRole_returns400() throws Exception {
        chat(bearer, "Question", List.of(message(null, "Q"), message("ASSISTANT", "R")))
                .andExpect(status().isBadRequest());
        chat(bearer, "Question", List.of(message("SYSTEM", "Q"), message("ASSISTANT", "R")))
                .andExpect(status().isBadRequest());
        assertThat(model.callCount()).isZero();
    }

    @Test
    void chat_withNonAlternatingHistory_returns400() throws Exception {
        chat(bearer, "Question", List.of(message("USER", "Q1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Historique de conversation invalide"));
        chat(bearer, "Question", List.of(message("ASSISTANT", "R1"), message("USER", "Q1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Historique de conversation invalide"));
        assertThat(model.callCount()).isZero();
    }

    // ---------- Ce qui est envoyé au modèle ----------

    @Test
    void chat_sendsInstructionsHistoryAndQuestionLastWithTheNineTools() throws Exception {
        model.thenReply("ok");

        chat(bearer, "Et les vis ?", List.of(message("USER", "Comment va le stock ?"), message("ASSISTANT", "Bien.")))
                .andExpect(status().isOk());

        Prompt prompt = model.lastPrompt();
        List<Message> messages = prompt.getInstructions();
        assertThat(messages).extracting(Message::getMessageType)
                .containsExactly(MessageType.SYSTEM, MessageType.USER, MessageType.ASSISTANT, MessageType.USER);
        assertThat(messages.getFirst().getText()).contains("RÈGLES ABSOLUES", "Marc Magasinier (magasinier)");
        assertThat(messages.getLast().getText()).isEqualTo("Et les vis ?");
        assertThat(((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks())
                .extracting(callback -> callback.getToolDefinition().name())
                .containsExactlyInAnyOrder("getStockOverview", "findProducts", "findSuppliers", "getProductsToOrder",
                        "getProductDetail", "getRecentMovements", "getOpenOrders", "getOrderDetail",
                        "prepareDraftOrder");
    }

    /** claude-opus-5-5 refuse temperature, top_p et top_k (400) : le code n'en fixe aucun. */
    @Test
    void chat_neverSendsSamplingParameters() throws Exception {
        model.thenReply("ok");

        chat(bearer, "Bonjour", List.of()).andExpect(status().isOk());

        ChatOptions options = model.lastPrompt().getOptions();
        assertThat(options.getTemperature()).isNull();
        assertThat(options.getTopP()).isNull();
        assertThat(options.getTopK()).isNull();
    }

    // ---------- Boucle d'outils : la seule écriture ----------

    /**
     * Scénario de la conception : le modèle demande prepareDraftOrder, Spring AI exécute l'outil, le modèle
     * reçoit le résultat puis répond. Le brouillon est réellement créé, avec les quantités du moteur de propositions.
     */
    @Test
    void chat_whenModelPreparesADraft_createsItWithTheProposalEngineQuantities() throws Exception {
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");
        // Attendu calculé AVANT la question, par le moteur de propositions (aperçu sans écriture)
        Map<Long, Integer> expectedLines = orderProposalService.previewProposals().stream()
                .filter(preview -> preview.supplierId() == supplierId)
                .filter(preview -> preview.proposedQuantity() > 0 && !preview.alreadyInDraft())
                .collect(Collectors.toMap(ProposalPreview::productId, ProposalPreview::proposedQuantity));
        assertThat(expectedLines).as("données de démo : TPU rouge en rupture").isNotEmpty();
        model.thenCallTools(toolCall("prepareDraftOrder", "{\"supplierId\":" + supplierId + "}"))
                .thenReply("Le brouillon est prêt : vérifiez-le puis validez-le dans « Bons de commande ».");

        String body = chat(bearer, "Prépare un bon pour Filaments Benelux", List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draftOrders.length()").value(1))
                .andExpect(jsonPath("$.draftOrders[0].status").value("DRAFT"))
                .andExpect(jsonPath("$.draftOrders[0].supplierName").value("Filaments Benelux"))
                .andExpect(jsonPath("$.draftOrders[0].validatedAt").doesNotExist())
                .andExpect(jsonPath("$.sources[0]").value("Préparation d'un brouillon"))
                .andReturn().getResponse().getContentAsString();

        long orderId = ((Number) JsonPath.read(body, "$.draftOrders[0].id")).longValue();
        // En base : un brouillon du fournisseur demandé, jamais validé, auteur = utilisateur connecté
        Map<String, Object> order = jdbcTemplate.queryForMap("""
                SELECT o.status, o.supplier_id, o.validated_at, o.expected_delivery_date, u.username
                FROM purchase_orders o LEFT JOIN users u ON u.id = o.created_by WHERE o.id = ?""", orderId);
        assertThat(order.get("status")).isEqualTo("DRAFT");
        assertThat(((Number) order.get("supplier_id")).longValue()).isEqualTo(supplierId);
        assertThat(order.get("validated_at")).isNull();
        assertThat(order.get("expected_delivery_date")).isNull();
        assertThat(order.get("username")).isEqualTo(MAGASINIER);
        assertThat(linesOf(orderId)).isEqualTo(expectedLines);

        // Le modèle a reçu le résultat de l'outil (JSON) dans son second appel
        assertThat(model.callCount()).isEqualTo(2);
        Map<String, Object> toolResult = parse(model.toolResponse("prepareDraftOrder"));
        assertThat(toolResult).containsEntry("prepared", true)
                .containsEntry("reference", JsonPath.read(body, "$.draftOrders[0].reference"))
                .containsEntry("addedLineCount", expectedLines.size());
    }

    /** Fournisseur sans rien à commander (ici : sans aucun produit) → aucun brouillon, réponse claire au modèle. */
    @Test
    void chat_whenSupplierHasNothingToOrder_createsNoDraft() throws Exception {
        long supplierId = supplierService.create(new SupplierRequest("Fournisseur sans besoin", null, null, 3)).id();
        int draftsBefore = draftCount();
        model.thenCallTools(toolCall("prepareDraftOrder", "{\"supplierId\":" + supplierId + "}"))
                .thenReply("Rien à commander chez ce fournisseur.");

        chat(bearer, "Prépare un bon pour ce fournisseur", List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draftOrders").isEmpty())
                .andExpect(jsonPath("$.sources[0]").value("Préparation d'un brouillon"));

        assertThat(draftCount()).isEqualTo(draftsBefore);
        assertThat(parse(model.toolResponse("prepareDraftOrder")))
                .containsEntry("prepared", false)
                .containsEntry("message", "Aucun produit de ce fournisseur n'est à commander");
    }

    /** Un identifiant inconnu n'interrompt pas la question : le modèle reçoit {"error": "…"} et peut le dire. */
    @Test
    void chat_withUnknownIdentifiers_sendsJsonErrorsBackToTheModel() throws Exception {
        long unknownSupplier = jdbcTemplate.queryForObject("SELECT max(id) + 1000 FROM suppliers", Long.class);
        long unknownProduct = jdbcTemplate.queryForObject("SELECT max(id) + 1000 FROM products", Long.class);
        int draftsBefore = draftCount();
        model.thenCallTools(
                        toolCall("prepareDraftOrder", "{\"supplierId\":" + unknownSupplier + "}"),
                        toolCall("getProductDetail", "{\"productId\":" + unknownProduct + "}"),
                        toolCall("getOrderDetail", "{\"reference\":\"BC-1999-9999\"}"))
                .thenReply("Je ne trouve ni ce fournisseur, ni ce produit, ni ce bon.");

        chat(bearer, "Question", List.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.draftOrders").isEmpty());

        assertThat(parse(model.toolResponse("prepareDraftOrder")))
                .containsExactly(Map.entry("error", "Fournisseur introuvable (id " + unknownSupplier + ")"));
        assertThat(parse(model.toolResponse("getProductDetail")))
                .containsExactly(Map.entry("error", "Produit introuvable (id " + unknownProduct + ")"));
        assertThat(parse(model.toolResponse("getOrderDetail")))
                .containsExactly(Map.entry("error", "Bon de commande introuvable (référence BC-1999-9999)"));
        assertThat(draftCount()).isEqualTo(draftsBefore);
    }

    /** Texte de recherche trop court : erreur renvoyée au modèle, qui peut reformuler. */
    @Test
    void chat_withInvalidSearchText_sendsTheValidationMessageToTheModel() throws Exception {
        model.thenCallTools(toolCall("findProducts", "{\"query\":\"a\"}")).thenReply("Précisez le produit.");

        chat(bearer, "Le produit a ?", List.of()).andExpect(status().isOk());

        assertThat(parse(model.toolResponse("findProducts")))
                .containsEntry("error", "Le texte recherché doit contenir entre 2 et 50 caractères");
    }

    // ---------- Limites d'appels d'outils ----------

    /** 5 appels du même outil (limite : 4 par outil) → 422 « trop de recherches ». */
    @Test
    void chat_whenOneToolIsCalledTooOften_returns422() throws Exception {
        model.thenCallTools(repeat("getStockOverview", "{}", 5));

        expectTooManySteps();
    }

    /** Les limites d'outils (ToolCallingManager partagé, voir AiConfig) s'appliquent aussi à Gemini. */
    @Test
    void chat_withGemini_toolLimitsApplyToo() throws Exception {
        gemini.thenCallTools(repeat("getStockOverview", "{}", 5));
        chooseAiProvider("google-genai");

        chat(bearer, "Question", List.of())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(AiFailure.TOO_MANY_STEPS.getMessage()));
        assertThat(model.callCount()).isZero();
    }

    /** prepareDraftOrder a sa propre limite, plus basse : 3. */
    @Test
    void chat_whenPrepareDraftOrderIsCalledFourTimes_returns422() throws Exception {
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");
        model.thenCallTools(repeat("prepareDraftOrder", "{\"supplierId\":" + supplierId + "}", 4));

        expectTooManySteps();
    }

    /** 11 appels au total, au plus 3 par outil (limite globale : 10) → 422, réparti sur deux tours de boucle. */
    @Test
    void chat_whenTotalToolCallsExceedTen_returns422() throws Exception {
        AssistantMessage.ToolCall[] firstRound = Stream.of(
                        repeat("getStockOverview", "{}", 3),
                        repeat("getOpenOrders", "{}", 3),
                        repeat("findSuppliers", "{\"query\":\"Benelux\"}", 3))
                .flatMap(Arrays::stream)
                .toArray(AssistantMessage.ToolCall[]::new);
        model.thenCallTools(firstRound).thenCallTools(repeat("findProducts", "{\"query\":\"PLA\"}", 2));

        expectTooManySteps();
        // Le premier tour (9 appels) a bien été exécuté et renvoyé au modèle
        assertThat(model.callCount()).isEqualTo(2);
    }

    // ---------- Fins de réponse et erreurs ----------

    @Test
    void chat_whenModelRefuses_returns422WithTheFrenchMessage() throws Exception {
        model.thenRespond(textWithFinishReason("", "refusal"));

        chat(bearer, "Écris un poème", List.of())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(AiFailure.REFUSED.getMessage()));
    }

    @Test
    void chat_whenProviderFails_returns502WithoutTechnicalDetails() throws Exception {
        model.thenFail(new IllegalStateException("401 authentication_error: invalid x-api-key"));

        chat(bearer, "Bonjour", List.of())
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value(AiFailure.PROVIDER_ERROR.getMessage()));
    }

    @Test
    void chat_whenAnswerIsCutByMaxTokens_returnsItMarkedTruncated() throws Exception {
        model.thenRespond(textWithFinishReason("Voici les 30 produits : …", "max_tokens"));

        chat(bearer, "Liste tout", List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Voici les 30 produits : …"))
                .andExpect(jsonPath("$.truncated").value(true));
    }

    // ---------- Journal ----------

    /** Ni la clé, ni la question, ni la réponse, ni les résultats d'outils dans les journaux. */
    @Test
    void chat_logsNeitherKeyNorConversationContent(CapturedOutput output) throws Exception {
        long supplierId = supplierIdByName(bearer, "Filaments Benelux");
        model.thenCallTools(toolCall("findSuppliers", "{\"query\":\"Benelux\"}"),
                        toolCall("prepareDraftOrder", "{\"supplierId\":" + supplierId + "}"))
                .thenReply("RÉPONSE-CONFIDENTIELLE");

        chat(bearer, "QUESTION-CONFIDENTIELLE pour Filaments Benelux", List.of()).andExpect(status().isOk());

        assertThat(output).contains("Appel IA", "issue=OK")
                .doesNotContain("QUESTION-CONFIDENTIELLE", "RÉPONSE-CONFIDENTIELLE", "test-key")
                // Résultat de l'outil (référence du brouillon, message) : jamais journalisé
                .doesNotContain("Brouillon prêt", "\"prepared\"");
    }

    // ---------- Outils ----------

    private ResultActions chat(String token, String message, List<Map<String, Object>> history) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("message", message);
        request.put("history", history);
        return mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(request)));
    }

    /** Requête d'un ancien client, qui choisissait encore le fournisseur à chaque question. */
    private ResultActions chatWithProviderField(String provider) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("message", "Bonjour");
        request.put("provider", provider);
        return mockMvc.perform(post("/api/assistant/chat").header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(request)));
    }

    private void expectTooManySteps() throws Exception {
        chat(bearer, "Question", List.of())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(AiFailure.TOO_MANY_STEPS.getMessage()));
    }

    private static Map<String, Object> message(String role, String content) {
        Map<String, Object> message = new HashMap<>();
        message.put("role", role);
        message.put("content", content);
        return message;
    }

    /** Le même appel d'outil répété (un identifiant d'appel neuf à chaque fois). */
    private static AssistantMessage.ToolCall[] repeat(String tool, String args, int count) {
        return IntStream.range(0, count).mapToObj(index -> toolCall(tool, args))
                .toArray(AssistantMessage.ToolCall[]::new);
    }

    /**
     * Lignes d'un bon relues en SQL. flush() d'abord : le test partage la session JPA de la requête (transaction
     * de test), les lignes ajoutées en cascade n'y sont écrites en base qu'au flush.
     */
    private Map<Long, Integer> linesOf(long orderId) {
        entityManager.flush();
        return jdbcTemplate.queryForList(
                        "SELECT product_id, quantity_ordered FROM purchase_order_lines WHERE purchase_order_id = ?",
                        orderId).stream()
                .collect(Collectors.toMap(row -> ((Number) row.get("product_id")).longValue(),
                        row -> ((Number) row.get("quantity_ordered")).intValue()));
    }

    private int draftCount() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM purchase_orders WHERE status = 'DRAFT'", Integer.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String json) {
        return jsonMapper.readValue(json, Map.class);
    }
}
