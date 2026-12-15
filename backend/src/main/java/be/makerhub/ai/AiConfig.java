package be.makerhub.ai;

import java.util.EnumMap;
import java.util.Map;

import com.google.genai.Client;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;

/**
 * Réglages de Spring AI propres à Prévistock.
 */
@Configuration
// Prix des modèles (app.ai.pricing), utilisés par AiCostCalculator
@EnableConfigurationProperties(AiPricing.class)
public class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    /** Message renvoyé au modèle pour une erreur imprévue : aucun détail technique ne lui est montré. */
    static final String UNEXPECTED_TOOL_ERROR = "Erreur interne de l'outil";

    /**
     * Un ChatClient pour Claude et un pour Gemini, afin que le responsable puisse changer de fournisseur dans les
     * paramètres de gestion sans redémarrer (le changement s'applique dès l'appel suivant).
     *
     * Pourquoi les construire ici : le ChatClient.Builder de Spring AI (ChatClientAutoConfiguration) attend UN seul
     * ChatModel ; avec deux modèles il serait ambigu. Il est donc désactivé (spring.ai.chat.client.enabled=false)
     * et remplacé par ces quelques lignes, qui reprennent ce qu'il apportait d'utile :
     * - le ToolCallingManager de Spring AI (bean), qui porte les limites d'appels d'outils (spring.ai.tools.limits)
     *   et notre traitement des erreurs d'outils (bean ci-dessous). Sans lui, ChatClient en créerait un par défaut,
     *   SANS ces garde-fous ;
     * - l'ObservationRegistry de l'application (observations des appels).
     * Les ChatClientCustomizer et les propriétés spring.ai.chat.client.* ne s'appliquent donc pas (aucun utilisé).
     * Le reste (modèle, clé, délais, nouvelles tentatives) est porté par chaque ChatModel, créé par Spring AI à
     * partir de application.yaml (pour Gemini, avec le client Google déclaré plus bas).
     * ObjectProvider : un modèle absent (désactivé par configuration) n'empêche pas
     * le démarrage, son fournisseur sera simplement « non configuré ».
     */
    @Bean
    AiChatClients aiChatClients(ObjectProvider<AnthropicChatModel> claude, ObjectProvider<GoogleGenAiChatModel> gemini,
                                ToolCallingManager toolCallingManager,
                                ObjectProvider<ObservationRegistry> observationRegistry) {
        ObservationRegistry registry = observationRegistry.getIfUnique(() -> ObservationRegistry.NOOP);
        Map<AiProvider, ChatClient> clients = new EnumMap<>(AiProvider.class);
        claude.ifAvailable(model ->
                clients.put(AiProvider.ANTHROPIC, chatClient(model, toolCallingManager, registry)));
        gemini.ifAvailable(model ->
                clients.put(AiProvider.GOOGLE_GEN_AI, chatClient(model, toolCallingManager, registry)));
        return new AiChatClients(clients);
    }

    /** Même construction que l'autoconfiguration de Spring AI : boucle d'outils par le ToolCallingManager partagé. */
    private static ChatClient chatClient(ChatModel model, ToolCallingManager toolCallingManager,
                                         ObservationRegistry registry) {
        return ChatClient.builder(model, registry, null, null,
                ToolCallingAdvisor.builder().toolCallingManager(toolCallingManager)).build();
    }

    /**
     * Client du SDK Google utilisé par le modèle Gemini ; remplace celui de l'autoconfiguration de Spring AI
     * (bean googleGenAiClient, @ConditionalOnMissingBean).
     *
     * Pourquoi : Gemini est désormais toujours créé, même si l'on n'utilise que Claude. Or le client de Spring AI
     * refuse une clé VIDE (IllegalStateException), ce qui empêcherait toute l'application de démarrer : le fichier
     * .env est lu comme des propriétés, une ligne « GEMINI_API_KEY= » vaut "" et non la valeur par défaut. Ici, une
     * clé absente ou vide est remplacée par « not-set » : l'application démarre et Gemini est simplement « non
     * configuré » (AiStatus), sans aucun appel réseau. Seul le mode « clé API » (Gemini Developer API) est pris en
     * charge : le mode Vertex AI (projet + région Google Cloud) n'est pas utilisé par Prévistock.
     */
    @Bean
    Client googleGenAiClient(@Value("${spring.ai.google.genai.api-key:}") String apiKey) {
        return Client.builder().apiKey(AiStatus.hasKey(apiKey) ? apiKey : AiStatus.KEY_NOT_SET).build();
    }

    /**
     * Ce que le modèle reçoit quand un outil échoue (produit inconnu, référence introuvable…) : il peut alors
     * le dire à l'utilisateur au lieu de faire échouer toute la question.
     *
     * Remplace le traitement par défaut de Spring AI (bean @ConditionalOnMissingBean) pour une raison précise :
     * Gemini relit chaque résultat d'outil comme du JSON, et un simple texte d'erreur ferait échouer l'appel.
     * Le résultat est donc TOUJOURS du JSON : {"error": "Produit introuvable (id 99)"}.
     * Erreurs attendues (404, règle métier, paramètre invalide) : leur message français est transmis.
     * Erreur imprévue : message neutre pour le modèle, pile complète dans le journal du serveur.
     * Thread interrompu (échéance globale dépassée) : l'exception est relancée, pour arrêter la question au lieu
     * de renvoyer au modèle une fausse « erreur d'outil ».
     */
    @Bean
    ToolExecutionExceptionProcessor toolExecutionExceptionProcessor(JsonMapper jsonMapper) {
        return exception -> {
            if (isInterruption(exception)) {
                throw exception;
            }
            return jsonMapper.writeValueAsString(Map.of("error", messageFor(exception)));
        };
    }

    /** Le thread a été interrompu (indicateur levé, ou InterruptedException dans les causes de l'erreur). */
    private static boolean isInterruption(ToolExecutionException exception) {
        if (Thread.currentThread().isInterrupted()) {
            return true;
        }
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof InterruptedException) {
                return true;
            }
        }
        return false;
    }

    private static String messageFor(ToolExecutionException exception) {
        Throwable cause = exception.getCause();
        if (cause instanceof ResourceNotFoundException
                || cause instanceof BusinessRuleException
                || cause instanceof IllegalArgumentException) {
            return cause.getMessage();
        }
        log.error("Erreur imprévue de l'outil {}", exception.getToolDefinition().name(), exception);
        return UNEXPECTED_TOOL_ERROR;
    }
}
