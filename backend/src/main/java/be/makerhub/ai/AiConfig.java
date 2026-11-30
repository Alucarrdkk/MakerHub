package be.makerhub.ai;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;

/**
 * Réglages de Spring AI propres à MakerHub.
 */
@Configuration
public class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    /** Message renvoyé au modèle pour une erreur imprévue : aucun détail technique ne lui est montré. */
    static final String UNEXPECTED_TOOL_ERROR = "Erreur interne de l'outil";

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
