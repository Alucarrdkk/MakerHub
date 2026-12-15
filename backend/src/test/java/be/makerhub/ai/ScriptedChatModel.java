package be.makerhub.ai;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

/**
 * Faux modèle de langage pour les tests : il rejoue, dans l'ordre, des réponses écrites d'avance et garde
 * chaque Prompt reçu. Aucune clé, aucun appel réseau.
 *
 * Il permet de tester la VRAIE boucle d'outils de Spring AI : une réponse « appelle l'outil X » est exécutée
 * par le ToolCallingAdvisor, puis le résultat de l'outil arrive dans le Prompt suivant (ToolResponseMessage).
 *
 * getOptions() renvoie des options d'appel d'outils : sans elles, ChatClient ne transmettrait pas les outils.
 */
public final class ScriptedChatModel implements ChatModel {

    /** Raison de fin d'une réponse normale (valeur de Claude). */
    public static final String END_TURN = "end_turn";

    private static final AtomicInteger TOOL_CALL_IDS = new AtomicInteger();

    private final Queue<Function<Prompt, ChatResponse>> script = new ConcurrentLinkedQueue<>();
    private final List<Prompt> prompts = new CopyOnWriteArrayList<>();

    /**
     * Branche ce faux modèle derrière un ChatModel simulé par Mockito (@MockitoBean) du contexte Spring :
     * ChatClient appelle alors ce script. À refaire à chaque test (Mockito réinitialise le bean simulé).
     *
     * @param defaultOptions fabrique des options renvoyées par getOptions() (neuves à chaque appel, comme un vrai
     *                       modèle), du type exact du modèle simulé : le simulé est une
     *                       sous-classe de AnthropicChatModel ou GoogleGenAiChatModel, dont getOptions() renvoie un
     *                       type plus précis (AnthropicChatOptions…) ; Java convertit vers ce type quand ChatClient
     *                       appelle getOptions() par l'interface ChatModel, un autre type ferait échouer l'appel.
     */
    public static ScriptedChatModel install(ChatModel mockedChatModel,
                                            Supplier<? extends ToolCallingChatOptions> defaultOptions) {
        ScriptedChatModel scripted = new ScriptedChatModel();
        when(mockedChatModel.getOptions()).thenAnswer(invocation -> defaultOptions.get());
        when(mockedChatModel.call(any(Prompt.class)))
                .thenAnswer(invocation -> scripted.call(invocation.<Prompt>getArgument(0)));
        return scripted;
    }

    // ---------- Script ----------

    /** Prochaine réponse : ce texte, terminé normalement. */
    public ScriptedChatModel thenReply(String text) {
        return thenRespond(text(text));
    }

    public ScriptedChatModel thenRespond(ChatResponse response) {
        return thenAnswer(prompt -> response);
    }

    /** Prochaine réponse : le modèle demande ces appels d'outils (exécutés par Spring AI). */
    public ScriptedChatModel thenCallTools(AssistantMessage.ToolCall... toolCalls) {
        return thenRespond(toolCalls(toolCalls));
    }

    /** Prochain appel : le fournisseur échoue (clé refusée, panne réseau…). */
    public ScriptedChatModel thenFail(RuntimeException exception) {
        return thenAnswer(prompt -> {
            throw exception;
        });
    }

    /** Réponse calculée à partir du Prompt reçu (ex. attendre un loquet dans un test de concurrence). */
    public ScriptedChatModel thenAnswer(Function<Prompt, ChatResponse> answer) {
        script.add(answer);
        return this;
    }

    // ---------- ChatModel ----------

    @Override
    public ChatResponse call(Prompt prompt) {
        prompts.add(prompt);
        Function<Prompt, ChatResponse> next = script.poll();
        if (next == null) {
            throw new AssertionError("Appel au modèle non prévu par le script (appel n° " + prompts.size() + ")");
        }
        return next.apply(prompt);
    }

    @Override
    public ChatOptions getOptions() {
        return ToolCallingChatOptions.builder().build();
    }

    // ---------- Ce que le modèle a reçu ----------

    public List<Prompt> prompts() {
        return List.copyOf(prompts);
    }

    public int callCount() {
        return prompts.size();
    }

    public Prompt lastPrompt() {
        return prompts.getLast();
    }

    /**
     * Résultats d'outils renvoyés au modèle pendant la question, dans l'ordre : le dernier Prompt contient
     * tout l'historique du tour (le ToolCallingAdvisor y ajoute chaque ToolResponseMessage).
     */
    public List<ToolResponseMessage.ToolResponse> toolResponses() {
        List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>();
        for (Message message : lastPrompt().getInstructions()) {
            if (message instanceof ToolResponseMessage toolResponseMessage) {
                responses.addAll(toolResponseMessage.getResponses());
            }
        }
        return responses;
    }

    /** Résultat (JSON) du seul appel de l'outil donné. */
    public String toolResponse(String toolName) {
        List<String> data = toolResponses().stream()
                .filter(response -> response.name().equals(toolName))
                .map(ToolResponseMessage.ToolResponse::responseData)
                .toList();
        if (data.size() != 1) {
            throw new AssertionError("Attendu un seul résultat de " + toolName + ", reçu " + data.size());
        }
        return data.getFirst();
    }

    // ---------- Fabriques de réponses ----------

    /** Demande d'appel d'outil telle que l'écrirait le modèle ; arguments en JSON (ex. {"supplierId":3}). */
    public static AssistantMessage.ToolCall toolCall(String toolName, String argumentsJson) {
        return new AssistantMessage.ToolCall("call-" + TOOL_CALL_IDS.incrementAndGet(), "function", toolName,
                argumentsJson);
    }

    public static ChatResponse text(String text) {
        return textWithFinishReason(text, END_TURN);
    }

    public static ChatResponse textWithFinishReason(String text, String finishReason) {
        return response(generation(new AssistantMessage(text), finishReason));
    }

    public static ChatResponse toolCalls(AssistantMessage.ToolCall... toolCalls) {
        AssistantMessage message = AssistantMessage.builder().content("").toolCalls(Arrays.asList(toolCalls)).build();
        return response(generation(message, "tool_use"));
    }

    /**
     * Bloc de RÉFLEXION tel que Spring AI le renvoie pour Claude : une génération distincte, avant le texte,
     * marquée par la métadonnée « signature » (ou « data » si la réflexion est masquée).
     */
    public static Generation reasoning(String text, String metadataKey, String finishReason) {
        AssistantMessage message = AssistantMessage.builder()
                .content(text)
                .properties(Map.of(metadataKey, "sig-123"))
                .build();
        return generation(message, finishReason);
    }

    public static Generation generation(AssistantMessage message, String finishReason) {
        return new Generation(message, ChatGenerationMetadata.builder().finishReason(finishReason).build());
    }

    public static ChatResponse response(Generation... generations) {
        return new ChatResponse(List.of(generations));
    }

    /** La même réponse, avec les jetons que le fournisseur indique (entrée, sortie et total). */
    public static ChatResponse withUsage(ChatResponse response, int promptTokens, int completionTokens,
                                         int totalTokens) {
        return new ChatResponse(response.getResults(), ChatResponseMetadata.builder()
                .usage(new DefaultUsage(promptTokens, completionTokens, totalTokens)).build());
    }
}
