package be.makerhub.ai;

import static be.makerhub.ai.ScriptedChatModel.generation;
import static be.makerhub.ai.ScriptedChatModel.reasoning;
import static be.makerhub.ai.ScriptedChatModel.response;
import static be.makerhub.ai.ScriptedChatModel.text;
import static be.makerhub.ai.ScriptedChatModel.textWithFinishReason;
import static be.makerhub.ai.ScriptedChatModel.toolCall;
import static be.makerhub.ai.ScriptedChatModel.toolCalls;
import static be.makerhub.ai.ScriptedChatModel.withUsage;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import be.makerhub.ai.usage.AiUsageService;
import be.makerhub.settings.AppSettingsService;

/**
 * Tests unitaires d'AiClient, seul point d'accès au modèle : un faux modèle (ScriptedChatModel) joue chaque
 * situation (réponse normale, refus, réponse coupée, panne, lenteur). Ni Spring, ni clé, ni réseau.
 * Les paramètres de gestion sont simulés : chaque test fixe le fournisseur effectif (calcul testé dans
 * AppSettingsServiceTest).
 */
@ExtendWith(OutputCaptureExtension.class)
class AiClientTest {

    private static final AiStatus CONFIGURED =
            new AiStatus("anthropic", "test-key", "claude-opus-5-5", "not-set", "gemini-3.5-flash");
    private static final AiStatus NOT_CONFIGURED =
            new AiStatus("anthropic", "not-set", "claude-opus-5-5", "not-set", "gemini-3.5-flash");
    /** Deux clés, Gemini par défaut. */
    private static final AiStatus BOTH_GEMINI_BY_DEFAULT =
            new AiStatus("google-genai", "test-key", "claude-opus-5-5", "gemini-key", "gemini-3.5-flash");

    /** Prix de test : 4 $ / 20 $ par million de jetons pour claude-opus-5-5, aucun prix pour Gemini. */
    private static final AiCostCalculator COST_CALCULATOR = new AiCostCalculator(new AiPricing(List.of(
            new AiPricing.ModelPrice("claude-opus-5-5", new BigDecimal("4.00"), new BigDecimal("20.00")))));

    /** Faux Claude (fournisseur par défaut de la plupart des tests) et faux Gemini. */
    private final ScriptedChatModel model = new ScriptedChatModel();
    private final ScriptedChatModel gemini = new ScriptedChatModel();
    /** Source du fournisseur effectif ; déclarée avant aiClient, qui en a besoin dès sa création. */
    private final AppSettingsService appSettingsService = mock(AppSettingsService.class);
    private final AiUsageService aiUsageService = mock(AiUsageService.class);
    private AiClient aiClient = clientWith(CONFIGURED, Duration.ZERO);

    @AfterEach
    void stopThreads() {
        aiClient.shutdown();
    }

    // ---------- Réponses normales ----------

    @Test
    void generate_withNormalAnswer_returnsTheStrippedTextAndTheConfiguredProviderAndModel() {
        model.thenReply("  Le stock va bien.\n");

        AiAnswer answer = aiClient.generate(prompt("Comment va le stock ?"));

        assertThat(answer.text()).isEqualTo("Le stock va bien.");
        assertThat(answer.truncated()).isFalse();
        assertThat(answer.provider()).isEqualTo(AiProvider.ANTHROPIC);
        assertThat(answer.model()).isEqualTo("claude-opus-5-5");
    }

    @Test
    void generate_sendsSystemPromptThenHistoryThenQuestionLast() {
        model.thenReply("ok");
        List<Message> history = List.of(new UserMessage("Question 1"), new AssistantMessage("Réponse 1"));

        aiClient.generate(new AiPrompt(AiFeature.ASSISTANT, "Consignes", history, "Question 2", null, Map.of(), "magasinier"));

        List<Message> sent = model.lastPrompt().getInstructions();
        assertThat(sent).extracting(Message::getMessageType)
                .containsExactly(MessageType.SYSTEM, MessageType.USER, MessageType.ASSISTANT, MessageType.USER);
        assertThat(sent).extracting(Message::getText)
                .containsExactly("Consignes", "Question 1", "Réponse 1", "Question 2");
    }

    /** Le JSON du rapport contient des accolades : il ne doit jamais passer par le moteur de gabarits. */
    @Test
    void generate_sendsBracesVerbatim() {
        model.thenReply("ok");
        String json = "{\"period\":{\"weekStart\":\"2026-11-23\"},\"note\":\"{name}\"}";

        aiClient.generate(new AiPrompt(AiFeature.ASSISTANT, "Consignes {x}", List.of(), json, null, Map.of(), null));

        assertThat(model.lastPrompt().getInstructions()).extracting(Message::getText)
                .containsExactly("Consignes {x}", json);
    }

    /** claude-opus-5-5 refuse temperature, top_p et top_k (erreur 400) : rien de tel ne doit être fixé. */
    @Test
    void generate_neverSetsSamplingParameters() {
        model.thenReply("ok");

        aiClient.generate(new AiPrompt(AiFeature.ASSISTANT, "Consignes", List.of(), "Question", new SampleTools(), Map.of(),
                "magasinier"));

        ChatOptions options = model.lastPrompt().getOptions();
        assertThat(options.getTemperature()).isNull();
        assertThat(options.getTopP()).isNull();
        assertThat(options.getTopK()).isNull();
        // Les outils fournis sont bien proposés au modèle
        assertThat(((ToolCallingChatOptions) options).getToolCallbacks())
                .extracting(callback -> callback.getToolDefinition().name())
                .containsExactly("sampleTool");
    }

    @Test
    void generate_withoutTools_proposesNoToolToTheModel() {
        model.thenReply("Rapport");

        aiClient.generate(new AiPrompt(AiFeature.ASSISTANT, "Consignes", List.of(), "{}", null, Map.of(), null));

        ToolCallingChatOptions options = (ToolCallingChatOptions) model.lastPrompt().getOptions();
        assertThat(options.getToolCallbacks()).isNullOrEmpty();
    }

    /** Gemini peut découper sa réponse en plusieurs morceaux : ils sont recollés dans l'ordre. */
    @Test
    void generate_joinsTextChunksInOrder() {
        model.thenRespond(response(
                generation(new AssistantMessage("Première partie, "), "STOP"),
                generation(new AssistantMessage("seconde partie."), "STOP")));

        assertThat(aiClient.generate(prompt("?")).text()).isEqualTo("Première partie, seconde partie.");
    }

    /** La réflexion interne de Claude (blocs « signature » ou « data ») ne doit jamais être montrée. */
    @Test
    void generate_neverReturnsReasoningBlocks() {
        model.thenRespond(response(
                reasoning("Je réfléchis : RÉFLEXION-VISIBLE", "signature", "end_turn"),
                reasoning("RÉFLEXION-MASQUÉE", "data", "end_turn"),
                generation(new AssistantMessage("Réponse finale."), "end_turn")));

        AiAnswer answer = aiClient.generate(prompt("?"));

        assertThat(answer.text()).isEqualTo("Réponse finale.");
    }

    // ---------- Fins de réponse particulières ----------

    @Test
    void generate_whenClaudeRefuses_throwsRefused() {
        model.thenRespond(textWithFinishReason("", "refusal"));

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.REFUSED);
    }

    @Test
    void generate_whenGeminiSafetyFilterBlocks_throwsRefused() {
        for (String reason : List.of("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION")) {
            model.thenRespond(textWithFinishReason("texte partiel", reason));

            assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.REFUSED);
        }
    }

    /** Réponse coupée par la limite de jetons : le texte est gardé, marqué « incomplet » (Claude et Gemini). */
    @Test
    void generate_whenMaxTokensReached_keepsTextAndMarksItTruncated() {
        model.thenRespond(textWithFinishReason("Début de réponse", "max_tokens"))
                .thenRespond(textWithFinishReason("Début de réponse", "MAX_TOKENS"));

        assertThat(aiClient.generate(prompt("?"))).satisfies(answer -> {
            assertThat(answer.text()).isEqualTo("Début de réponse");
            assertThat(answer.truncated()).isTrue();
        });
        assertThat(aiClient.generate(prompt("?")).truncated()).isTrue();
    }

    /** Le ToolCallingAdvisor renvoie la limite d'outils comme une réponse (sans exception). */
    @Test
    void generate_whenToolLimitReturnedAsFinishReason_throwsTooManySteps() {
        model.thenRespond(textWithFinishReason("Total tool call limit (10) exceeded",
                ToolCallLimitExceededException.FINISH_REASON));

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.TOO_MANY_STEPS);
    }

    @Test
    void generate_whenToolLimitThrown_throwsTooManySteps() {
        model.thenFail(new ToolCallLimitExceededException(null, 10,
                ToolExecutionResult.builder().conversationHistory(List.of()).build()));

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.TOO_MANY_STEPS);
    }

    // ---------- Erreurs du fournisseur ----------

    @Test
    void generate_whenProviderFails_throwsProviderErrorKeepingTheCause() {
        IllegalStateException providerError = new IllegalStateException("401 invalid x-api-key");
        model.thenFail(providerError);

        assertThatThrownBy(() -> aiClient.generate(prompt("?")))
                .isInstanceOfSatisfying(AiException.class,
                        exception -> assertThat(exception.getFailure()).isEqualTo(AiFailure.PROVIDER_ERROR))
                .hasCause(providerError);
    }

    @Test
    void generate_withBlankAnswer_throwsProviderError() {
        model.thenReply("   ");

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.PROVIDER_ERROR);
    }

    /** Réflexion seule, sans texte ni limite de jetons atteinte : réponse anormale du fournisseur. */
    @Test
    void generate_withOnlyReasoningAndNoText_throwsProviderError() {
        model.thenRespond(response(reasoning("Je réfléchis", "signature", "end_turn")));

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.PROVIDER_ERROR);
    }

    /**
     * Aucun morceau de réponse : c'est ce que Spring AI renvoie quand Claude refuse sans écrire un mot (raison de
     * fin perdue). Une vraie panne lève une exception : ce cas est donc traité comme un refus (422), pas comme
     * une erreur du fournisseur qui inviterait à tort à vérifier la clé API.
     */
    @Test
    void generate_withNoGeneration_throwsRefused() {
        model.thenRespond(new ChatResponse(List.of()));

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.REFUSED);
    }

    /** Tout le budget de jetons consommé en réflexion, sans un mot de réponse : question trop vaste (Claude et Gemini). */
    @Test
    void generate_withNoTextAndMaxTokensReached_throwsTooComplex() {
        model.thenRespond(response(
                        reasoning("Je réfléchis longuement", "signature", "max_tokens"),
                        generation(new AssistantMessage(""), "max_tokens")))
                .thenRespond(textWithFinishReason("", "MAX_TOKENS"));

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.TOO_COMPLEX);
        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.TOO_COMPLEX);
    }

    /** Pensées de Gemini (métadonnée isThought, si include-thoughts était activé) : jamais montrées. */
    @Test
    void generate_neverReturnsGeminiThoughts() {
        model.thenRespond(response(
                generation(AssistantMessage.builder().content("PENSÉE-GEMINI")
                        .properties(Map.of("isThought", true)).build(), "STOP"),
                generation(AssistantMessage.builder().content("Réponse finale.")
                        .properties(Map.of("isThought", false)).build(), "STOP")));

        assertThat(aiClient.generate(prompt("?")).text()).isEqualTo("Réponse finale.");
    }

    // ---------- Jetons et coût ----------

    /**
     * Une question avec un appel d'outil = deux allers-retours avec le modèle : le coût porte sur les jetons
     * des DEUX (additionnés par le ToolCallingAdvisor de Spring AI), pas seulement sur ceux du dernier.
     */
    @Test
    void generate_withToolLoop_costsTheTokensOfEveryRound() {
        model.thenRespond(withUsage(toolCalls(toolCall("sampleTool", "{}")), 1_000, 50, 1_050))
                .thenRespond(withUsage(text("Fini."), 1_200, 80, 1_280));

        AiAnswer answer = aiClient.generate(new AiPrompt(AiFeature.ASSISTANT, "Consignes", List.of(), "Question", new SampleTools(),
                Map.of(), "magasinier"));

        // 2 200 × 4 / 1 000 000 + 130 × 20 / 1 000 000 = 0,0088 + 0,0026
        assertThat(answer.cost()).isEqualTo(new AiCost(2_200, 130, new BigDecimal("0.011400")));
    }

    @Test
    void generate_logsTokensAndEstimatedCost(CapturedOutput output) {
        model.thenRespond(withUsage(text("ok"), 13_331, 876, 14_207));

        aiClient.generate(prompt("?"));

        assertThat(output).contains("jetons entrée=13331 sortie=876, coût estimé=0.070844 $");
    }

    /** Sans jetons renvoyés par le fournisseur : coût inconnu, rien d'inventé. */
    @Test
    void generate_withoutUsage_hasAnUnknownCost() {
        model.thenReply("ok");

        assertThat(aiClient.generate(prompt("?")).cost()).isEqualTo(AiCost.UNKNOWN);
    }

    // ---------- Configuration ----------

    @Test
    void generate_whenNotConfigured_throwsNotConfiguredWithoutCallingTheModel() {
        aiClient = clientWith(NOT_CONFIGURED, Duration.ZERO);

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.NOT_CONFIGURED);
        assertThat(model.callCount()).isZero();
        // Sans aucune clé, la réponse ne demande même pas de lire les paramètres en base
        verify(appSettingsService, never()).effectiveAiProvider();
    }

    /** Modèle désactivé par configuration : Spring AI ne l'a pas créé, il n'a donc pas de ChatClient. */
    @Test
    void generate_whenNoChatClientIsAvailable_throwsNotConfigured() {
        aiClient = new AiClient(new AiChatClients(Map.of()), CONFIGURED, appSettingsService, COST_CALCULATOR,
                aiUsageService, Duration.ZERO);

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.NOT_CONFIGURED);
    }

    // ---------- Fournisseur effectif ----------

    /** Fournisseur effectif (choisi par le responsable) : SON modèle est appelé, et la réponse l'indique. */
    @Test
    void generate_callsTheEffectiveProviderOnly() {
        aiClient = clientWith(BOTH_GEMINI_BY_DEFAULT, Duration.ZERO);
        givenEffectiveProvider(AiProvider.ANTHROPIC);
        model.thenReply("Réponse de Claude");

        AiAnswer answer = aiClient.generate(prompt("?"));

        assertThat(answer.text()).isEqualTo("Réponse de Claude");
        assertThat(answer.provider()).isEqualTo(AiProvider.ANTHROPIC);
        assertThat(answer.model()).isEqualTo("claude-opus-5-5");
        assertThat(gemini.callCount()).isZero();
    }

    /** Le fournisseur effectif est relu à CHAQUE appel : un changement de paramètre s'applique sans redémarrer. */
    @Test
    void generate_readsTheEffectiveProviderAtEachCall() {
        aiClient = clientWith(BOTH_GEMINI_BY_DEFAULT, Duration.ZERO);
        gemini.thenReply("Réponse de Gemini");
        model.thenReply("Réponse de Claude");

        assertThat(aiClient.generate(prompt("?")).provider()).isEqualTo(AiProvider.GOOGLE_GEN_AI);
        givenEffectiveProvider(AiProvider.ANTHROPIC);
        assertThat(aiClient.generate(prompt("?")).provider()).isEqualTo(AiProvider.ANTHROPIC);

        assertThat(gemini.callCount()).isEqualTo(1);
        assertThat(model.callCount()).isEqualTo(1);
    }

    /** Le journal indique le fournisseur qui a réellement répondu, pas celui par défaut de la configuration. */
    @Test
    void generate_logsTheProviderActuallyUsed(CapturedOutput output) {
        aiClient = clientWith(BOTH_GEMINI_BY_DEFAULT, Duration.ZERO);
        givenEffectiveProvider(AiProvider.ANTHROPIC);
        model.thenReply("ok");

        aiClient.generate(prompt("?"));

        assertThat(output).contains("fournisseur=anthropic, modèle=claude-opus-5-5")
                .doesNotContain("fournisseur=google-genai");
    }

    // ---------- Échéance globale ----------

    @Test
    void generate_withDeadline_returnsTheAnswerComputedOnAnotherThread() {
        aiClient = clientWith(CONFIGURED, Duration.ofSeconds(10));
        model.thenReply("Réponse dans les temps");

        assertThat(aiClient.generate(prompt("?")).text()).isEqualTo("Réponse dans les temps");
    }

    /** Modèle trop lent : l'utilisateur reçoit TIMEOUT vite, et l'appel en cours est interrompu. */
    @Test
    void generate_whenModelIsTooSlow_throwsTimeoutAndInterruptsTheCall() throws Exception {
        aiClient = clientWith(CONFIGURED, Duration.ofMillis(100));
        CountDownLatch interrupted = new CountDownLatch(1);
        model.thenAnswer(prompt -> {
            try {
                Thread.sleep(30_000);
            } catch (InterruptedException exception) {
                interrupted.countDown();
            }
            return ScriptedChatModel.text("trop tard");
        });

        long start = System.nanoTime();
        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.TIMEOUT);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        assertThat(interrupted.await(5, TimeUnit.SECONDS)).as("appel interrompu").isTrue();
    }

    /**
     * L'appel abandonné à l'échéance échoue à son tour quand il est interrompu : ce n'est pas une panne du
     * fournisseur, seule la ligne TIMEOUT doit apparaître dans le journal.
     */
    @Test
    void generate_whenTimedOutCallFailsAfterInterruption_logsNoProviderError(CapturedOutput output) throws Exception {
        aiClient = clientWith(CONFIGURED, Duration.ofMillis(100));
        CountDownLatch failed = new CountDownLatch(1);
        model.thenAnswer(prompt -> {
            try {
                Thread.sleep(30_000);
                return ScriptedChatModel.text("trop tard");
            } catch (InterruptedException exception) {
                throw new IllegalStateException("I/O interrompue", exception);
            } finally {
                failed.countDown();
            }
        });

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.TIMEOUT);
        assertThat(failed.await(5, TimeUnit.SECONDS)).isTrue();
        // Laisse au thread abandonné le temps de traiter son échec (c'est là qu'un WARN serait écrit)
        aiClient.shutdown();
        Thread.sleep(200);

        assertThat(output).contains("issue=TIMEOUT").doesNotContain("Erreur du fournisseur d'IA");
    }

    @Test
    void generate_withDeadline_stillTranslatesProviderErrors() {
        aiClient = clientWith(CONFIGURED, Duration.ofSeconds(10));
        model.thenFail(new IllegalStateException("panne"));

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.PROVIDER_ERROR);
    }

    // ---------- Journal ----------

    /** Une ligne par appel, sans la clé ni le texte échangé (question, réponse). */
    @Test
    void generate_logsOneLineWithoutKeyNorContent(CapturedOutput output) {
        model.thenReply("RÉPONSE-CONFIDENTIELLE");

        aiClient.generate(prompt("QUESTION-CONFIDENTIELLE"));

        assertThat(output).contains("Appel IA", "utilisateur=magasinier", "fournisseur=anthropic",
                        "modèle=claude-opus-5-5", "issue=OK")
                .doesNotContain("QUESTION-CONFIDENTIELLE", "RÉPONSE-CONFIDENTIELLE", "test-key");
    }

    @Test
    void generate_logsTheFailureOutcomeWithoutContent(CapturedOutput output) {
        model.thenRespond(textWithFinishReason("RÉPONSE-CONFIDENTIELLE", "refusal"));

        assertFailure(() -> aiClient.generate(prompt("QUESTION-CONFIDENTIELLE")), AiFailure.REFUSED);

        assertThat(output).contains("issue=REFUSED")
                .doesNotContain("QUESTION-CONFIDENTIELLE", "RÉPONSE-CONFIDENTIELLE", "test-key");
    }

    // ---------- Suivi du coût ----------

    @Test
    void generate_recordsTheCallWithItsCost() {
        model.thenRespond(withUsage(text("ok"), 1000, 100, 1100));

        aiClient.generate(prompt("?"));

        // 1 000 × 4 $ / 1 000 000 + 100 × 20 $ / 1 000 000
        verify(aiUsageService).record(AiFeature.ASSISTANT, "magasinier", CONFIGURED.statusOf(AiProvider.ANTHROPIC),
                new AiCost(1000, 100, new BigDecimal("0.006000")), "OK");
    }

    /** Un refus a consommé des jetons : il compte dans la dépense. */
    @Test
    void generate_recordsTheCostOfAFailedCall() {
        model.thenRespond(withUsage(textWithFinishReason("non", "refusal"), 1000, 0, 1000));

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.REFUSED);

        verify(aiUsageService).record(AiFeature.ASSISTANT, "magasinier", CONFIGURED.statusOf(AiProvider.ANTHROPIC),
                new AiCost(1000, 0, new BigDecimal("0.004000")), "REFUSED");
    }

    /** Sans clé, aucun appel n'est tenté : il n'y a rien à compter. */
    @Test
    void generate_whenNotConfigured_recordsNothing() {
        aiClient = clientWith(NOT_CONFIGURED, Duration.ZERO);

        assertFailure(() -> aiClient.generate(prompt("?")), AiFailure.NOT_CONFIGURED);

        verifyNoInteractions(aiUsageService);
    }

    /** La réponse est déjà obtenue et payée : un enregistrement en panne ne doit pas en priver l'utilisateur. */
    @Test
    void generate_whenRecordingFails_stillReturnsTheAnswer(CapturedOutput output) {
        doThrow(new IllegalStateException("base indisponible")).when(aiUsageService)
                .record(any(), any(), any(), any(), any());
        model.thenReply("Le stock va bien.");

        assertThat(aiClient.generate(prompt("?")).text()).isEqualTo("Le stock va bien.");
        assertThat(output).contains("Coût de l'appel IA non enregistré");
    }

    // ---------- Outils ----------

    /** Client avec cette configuration ; sans choix du responsable, le fournisseur effectif est celui par défaut. */
    private AiClient clientWith(AiStatus status, Duration timeout) {
        AiChatClients chatClients = new AiChatClients(Map.of(
                AiProvider.ANTHROPIC, ChatClient.builder(model).build(),
                AiProvider.GOOGLE_GEN_AI, ChatClient.builder(gemini).build()));
        givenEffectiveProvider(status.defaultProvider().orElse(null));
        return new AiClient(chatClients, status, appSettingsService, COST_CALCULATOR, aiUsageService,
                timeout);
    }

    private void givenEffectiveProvider(AiProvider provider) {
        when(appSettingsService.effectiveAiProvider()).thenReturn(Optional.ofNullable(provider));
    }

    private static AiPrompt prompt(String question) {
        return new AiPrompt(AiFeature.ASSISTANT, "Consignes", List.of(), question, null, Map.of(), "magasinier");
    }

    private static void assertFailure(Runnable call, AiFailure expected) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AiException.class, exception -> {
                    assertThat(exception.getFailure()).isEqualTo(expected);
                    assertThat(exception.getMessage()).isEqualTo(expected.getMessage());
                });
    }

    /** Outil minimal pour vérifier que les outils fournis sont transmis au modèle. */
    static class SampleTools {

        @Tool(description = "Outil de test")
        public String sampleTool() {
            return "ok";
        }
    }
}
