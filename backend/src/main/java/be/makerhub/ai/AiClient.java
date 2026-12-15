package be.makerhub.ai;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import be.makerhub.ai.usage.AiUsageService;
import be.makerhub.settings.AppSettingsService;

/**
 * SEUL point d'accès au modèle d'IA, partagé par l'assistant et le rapport hebdomadaire.
 *
 * Il n'utilise que l'API commune de Spring AI (ChatClient) : le même code sert pour Claude et pour Gemini.
 * Le fournisseur est TOUJOURS le fournisseur effectif, choisi par le responsable dans les paramètres de gestion
 * (AppSettingsService.effectiveAiProvider), relu à chaque appel : un changement s'applique dès l'appel suivant. Il :
 * - refuse l'appel si aucun fournisseur n'a de clé API (aucun appel réseau) ;
 * - applique une échéance globale (app.ai.request-timeout), boucle d'outils comprise ;
 * - interprète la fin de la réponse (refus, limite d'outils, réponse coupée) ;
 * - traduit toute erreur en AiException, avec un message français prêt à afficher ;
 * - calcule le coût estimé de l'appel (AiCostCalculator), à partir des jetons renvoyés par le fournisseur ;
 * - enregistre l'appel et son coût (AiUsageService), pour le total affiché au responsable ;
 * - journalise une ligne par appel (fournisseur, modèle, durée, jetons, coût, issue), JAMAIS la clé ni le contenu échangé.
 *
 * Aucune température, top_p, top_k ni tool_choice n'est fixée ici : claude-opus-5-5 les refuse (erreur 400),
 * et Spring AI ne les envoie que si on les renseigne.
 */
@Component
public class AiClient {

    private static final Logger log = LoggerFactory.getLogger(AiClient.class);

    /**
     * Fins de réponse qui signalent un refus : « refusal » chez Claude ; filtres de sécurité chez Gemini.
     * Comparées en majuscules, car Claude les écrit en minuscules et Gemini en majuscules.
     */
    private static final Set<String> REFUSAL_REASONS =
            Set.of("REFUSAL", "SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION");

    /** Fin de réponse « limite de jetons atteinte » (max_tokens chez Claude, MAX_TOKENS chez Gemini). */
    private static final String MAX_TOKENS = "MAX_TOKENS";

    /**
     * Clés des métadonnées qui marquent un bloc de RÉFLEXION chez Claude (« signature » : réflexion visible,
     * « data » : réflexion masquée). Spring AI renvoie chaque bloc de réflexion comme une réponse distincte,
     * placée AVANT le texte : sans ce filtre, la réflexion interne du modèle serait affichée à l'utilisateur.
     */
    private static final Set<String> CLAUDE_REASONING_METADATA_KEYS = Set.of("signature", "data");

    /**
     * Métadonnée posée par Spring AI sur chaque morceau de réponse de Gemini : vraie pour un morceau de
     * réflexion. Gemini ne renvoie sa réflexion que si include-thoughts est activé (pas le cas ici) :
     * le filtre protège d'un changement de configuration.
     */
    private static final String GEMINI_THOUGHT_METADATA_KEY = "isThought";

    private final AiChatClients chatClients;
    private final AiStatus aiStatus;
    // Source du fournisseur effectif. Pas de cycle : AppSettingsService ne dépend que d'AiStatus côté IA
    private final AppSettingsService appSettingsService;
    private final AiCostCalculator costCalculator;
    private final AiUsageService aiUsageService;
    private final Duration requestTimeout;

    /**
     * Threads virtuels pour l'échéance globale : chaque appel attend surtout le réseau, un thread virtuel ne
     * coûte presque rien. Créé ici plutôt que déclaré comme bean : un bean Executor remplacerait l'exécuteur
     * par défaut de Spring Boot pour toute l'application.
     */
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    /**
     * @param chatClients    un ChatClient par fournisseur (construits par AiConfig)
     * @param requestTimeout échéance globale d'un appel ; 0 = pas d'échéance, appel dans le thread courant (tests)
     */
    public AiClient(AiChatClients chatClients, AiStatus aiStatus, AppSettingsService appSettingsService,
                    AiCostCalculator costCalculator, AiUsageService aiUsageService,
                    @Value("${app.ai.request-timeout}") Duration requestTimeout) {
        this.chatClients = chatClients;
        this.aiStatus = aiStatus;
        this.appSettingsService = appSettingsService;
        this.costCalculator = costCalculator;
        this.aiUsageService = aiUsageService;
        this.requestTimeout = requestTimeout;
    }

    /**
     * Envoie la conversation au modèle (avec ses outils éventuels) et renvoie sa réponse vérifiée.
     *
     * @throws AiException NOT_CONFIGURED, REFUSED, TOO_MANY_STEPS, TOO_COMPLEX, PROVIDER_ERROR ou TIMEOUT
     */
    public AiAnswer generate(AiPrompt prompt) {
        AiProviderStatus target = effectiveProvider();
        ChatClient chatClient = chatClients.forProvider(target.provider())
                .orElseThrow(() -> new AiException(AiFailure.NOT_CONFIGURED));
        long start = System.nanoTime();
        ChatResponse response = null;
        try {
            response = callWithDeadline(() -> call(chatClient, prompt));
            AiCost cost = costOf(target, response);
            AiAnswer answer = toAnswer(response, target, cost);
            trackCall(prompt, target, start, cost, answer.truncated() ? "TRUNCATED" : "OK");
            return answer;
        } catch (AiException exception) {
            // Un appel en échec peut avoir consommé des jetons (et donc coûté) : ils sont suivis aussi
            trackCall(prompt, target, start, costOf(target, response), exception.getFailure().name());
            throw exception;
        }
    }

    /**
     * Coût de l'appel. Les jetons lus sont ceux de TOUTE la question : le ToolCallingAdvisor de Spring AI
     * additionne ceux de chaque aller-retour de la boucle d'outils (vérifié par AiClientTest).
     */
    private AiCost costOf(AiProviderStatus target, ChatResponse response) {
        Usage usage = response == null ? null : response.getMetadata().getUsage();
        return costCalculator.costOf(target.model(), usage);
    }

    /**
     * Fournisseur qui répondra : le fournisseur effectif. Vérifié AVANT de lire les paramètres : sans aucune clé,
     * la réponse « non configuré » (503) ne demande même pas d'accès à la base.
     */
    private AiProviderStatus effectiveProvider() {
        if (!aiStatus.isConfigured()) {
            throw new AiException(AiFailure.NOT_CONFIGURED);
        }
        // Au moins un fournisseur est configuré : le fournisseur effectif l'est donc aussi (repli sur un
        // fournisseur qui a une clé, voir AppSettingsService.effectiveAiProvider)
        return aiStatus.statusOf(appSettingsService.effectiveAiProvider().orElseThrow());
    }

    /** Appel Spring AI : consignes, historique, puis le dernier message ; la boucle d'outils est gérée par ChatClient. */
    private static ChatResponse call(ChatClient chatClient, AiPrompt prompt) {
        // Messages construits nous-mêmes et passés par messages(...) : leur texte n'est jamais interprété comme
        // un gabarit (les accolades du JSON du rapport restent telles quelles)
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(prompt.systemPrompt()));
        messages.addAll(prompt.history());
        messages.add(new UserMessage(prompt.userMessage()));

        ChatClient.ChatClientRequestSpec request = chatClient.prompt().messages(messages);
        if (prompt.tools() != null) {
            request = request.tools(prompt.tools()).toolContext(prompt.toolContext());
        }
        return request.call().chatResponse();
    }

    /**
     * Exécute l'appel avec l'échéance globale. Sur un autre thread : si l'échéance est dépassée, ce thread est
     * interrompu et l'utilisateur reçoit un message clair au lieu d'attendre indéfiniment.
     * Les outils n'utilisent pas le contexte de sécurité (l'utilisateur leur est transmis par le toolContext) :
     * changer de thread ne leur fait rien perdre.
     */
    private ChatResponse callWithDeadline(ModelCall modelCall) {
        if (requestTimeout.isZero()) {
            return callTranslatingErrors(modelCall, new AtomicBoolean(false));
        }
        AtomicBoolean abandoned = new AtomicBoolean(false);
        Future<ChatResponse> future = executor.submit(() -> callTranslatingErrors(modelCall, abandoned));
        try {
            return future.get(requestTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            // Marqué AVANT l'interruption : l'échec qu'elle provoque dans l'appel abandonné n'est pas une panne
            abandoned.set(true);
            future.cancel(true);
            throw new AiException(AiFailure.TIMEOUT, exception);
        } catch (InterruptedException exception) {
            abandoned.set(true);
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new AiException(AiFailure.PROVIDER_ERROR, exception);
        } catch (ExecutionException exception) {
            throw toAiException(exception.getCause());
        }
    }

    /**
     * @param abandoned vrai si plus personne n'attend cet appel (échéance dépassée) : son échec, provoqué par
     *                  l'interruption, n'est alors pas journalisé comme une erreur du fournisseur (la ligne
     *                  TIMEOUT suffit) ; l'exception levée n'est lue par personne.
     */
    private static ChatResponse callTranslatingErrors(ModelCall modelCall, AtomicBoolean abandoned) {
        try {
            return modelCall.call();
        } catch (RuntimeException exception) {
            if (abandoned.get()) {
                throw new AiException(AiFailure.TIMEOUT, exception);
            }
            throw toAiException(exception);
        }
    }

    /**
     * Toute erreur qui n'est pas déjà une AiException est une erreur du fournisseur (clé refusée, quota, réseau…).
     * Volontairement sans dépendre des classes d'erreur des SDK : même traitement pour Claude et Gemini.
     */
    private static AiException toAiException(Throwable error) {
        if (error instanceof AiException aiException) {
            return aiException;
        }
        if (error instanceof ToolCallLimitExceededException) {
            return new AiException(AiFailure.TOO_MANY_STEPS, error);
        }
        // Classe et message seulement (les SDK n'y mettent pas la clé) : de quoi diagnostiquer sans contenu métier
        // Cause d'origine ajoutée : Spring AI enveloppe l'erreur HTTP de Gemini dans un message générique
        // (« Failed to generate content ») qui ne dit pas si c'est la clé, le quota ou une surcharge
        Throwable rootCause = rootCause(error);
        log.warn("Erreur du fournisseur d'IA : {} : {} (cause d'origine : {} : {})", error.getClass().getName(),
                error.getMessage(), rootCause.getClass().getName(), rootCause.getMessage());
        return new AiException(AiFailure.PROVIDER_ERROR, error);
    }

    /** Dernière cause de la chaîne d'erreurs (l'erreur elle-même si elle n'a pas de cause). */
    private static Throwable rootCause(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    /**
     * Vérifie la fin de la réponse. Les refus et la limite d'outils n'arrivent pas comme des exceptions mais
     * comme une « raison de fin » (finishReason) : on les y lit.
     */
    private static AiAnswer toAnswer(ChatResponse response, AiProviderStatus target, AiCost cost) {
        List<Generation> generations = response == null ? List.of() : response.getResults();
        // Réponse SANS AUCUN morceau : la raison de fin est perdue. Cas connu : Claude refuse sans écrire un mot
        // (stop_reason « refusal », contenu vide) ; Spring AI 2.0.1 renvoie alors une réponse vide, sans
        // métadonnées. Une vraie panne du fournisseur (clé refusée, réseau, quota) lève une exception et
        // n'arrive pas ici : on traite donc ce cas comme une absence de réponse du modèle, c'est-à-dire un refus.
        if (generations.isEmpty()) {
            throw new AiException(AiFailure.REFUSED);
        }
        // Tous les morceaux d'une même réponse portent la même raison de fin : on lit celle du dernier
        String finishReason = Objects.requireNonNullElse(generations.getLast().getMetadata().getFinishReason(), "");
        // Le ToolCallingAdvisor de Spring AI renvoie la limite d'outils comme une réponse, sans exception
        if (ToolCallLimitExceededException.FINISH_REASON.equals(finishReason)) {
            throw new AiException(AiFailure.TOO_MANY_STEPS);
        }
        String normalizedReason = finishReason.toUpperCase(Locale.ROOT);
        if (REFUSAL_REASONS.contains(normalizedReason)) {
            throw new AiException(AiFailure.REFUSED);
        }
        boolean truncated = MAX_TOKENS.equals(normalizedReason);
        String text = answerText(generations);
        if (text.isBlank()) {
            // Limite de jetons atteinte sans un mot de réponse : tout le budget est parti en réflexion.
            // Ce n'est pas une panne : la question doit être plus précise
            throw new AiException(truncated ? AiFailure.TOO_COMPLEX : AiFailure.PROVIDER_ERROR);
        }
        return new AiAnswer(text.strip(), truncated, target.provider(), target.model(), cost);
    }

    /**
     * Texte de la réponse : les morceaux de texte dans l'ordre, sans les morceaux de réflexion (Claude et Gemini,
     * voir isReasoning). Gemini peut découper sa réponse en plusieurs morceaux : ils sont recollés.
     */
    private static String answerText(List<Generation> generations) {
        return generations.stream()
                .filter(generation -> !isReasoning(generation))
                .map(generation -> generation.getOutput().getText())
                .filter(Objects::nonNull)
                .collect(Collectors.joining());
    }

    /** Morceau de réflexion interne du modèle, jamais montré : bloc signé ou masqué de Claude, « pensée » de Gemini. */
    private static boolean isReasoning(Generation generation) {
        Map<String, Object> metadata = generation.getOutput().getMetadata();
        return metadata.keySet().stream().anyMatch(CLAUDE_REASONING_METADATA_KEYS::contains)
                || Boolean.TRUE.equals(metadata.get(GEMINI_THOUGHT_METADATA_KEY));
    }

    /** Suit un appel terminé, réussi ou non : une ligne dans le journal, une ligne en base pour le total des coûts. */
    private void trackCall(AiPrompt prompt, AiProviderStatus target, long start, AiCost cost, String outcome) {
        logCall(prompt, target, start, cost, outcome);
        try {
            aiUsageService.record(prompt.feature(), prompt.username(), target, cost, outcome);
        } catch (RuntimeException exception) {
            // La réponse est déjà obtenue (et payée) : un suivi en panne ne doit pas en priver l'utilisateur
            log.warn("Coût de l'appel IA non enregistré : {}", exception.getMessage());
        }
    }

    /**
     * Une ligne par appel, sans contenu : on y lit qui a demandé quoi, combien de temps et de jetons cela
     * a coûté, et comment cela s'est terminé. Les outils appelés sont journalisés par l'assistant.
     */
    private static void logCall(AiPrompt prompt, AiProviderStatus target, long start, AiCost cost,
                                String outcome) {
        long durationMs = Duration.ofNanos(System.nanoTime() - start).toMillis();
        log.info("Appel IA : utilisateur={}, fournisseur={}, modèle={}, durée={} ms, jetons entrée={} sortie={}, "
                        + "coût estimé={} $, longueur du message={}, issue={}",
                Objects.requireNonNullElse(prompt.username(), "tâche planifiée"), target.provider().id(),
                target.model(), durationMs, orUnknown(cost.inputTokens()), orUnknown(cost.outputTokens()),
                orUnknown(cost.estimatedUsd()), prompt.userMessage().length(), outcome);
    }

    /** « ? » pour une valeur inconnue dans le journal. */
    private static Object orUnknown(Object value) {
        return value == null ? "?" : value;
    }

    /** Arrête proprement les threads encore en cours à l'arrêt de l'application. */
    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /** L'appel au modèle, exécuté dans le thread courant ou sur un thread virtuel selon l'échéance. */
    @FunctionalInterface
    private interface ModelCall {
        ChatResponse call();
    }
}
