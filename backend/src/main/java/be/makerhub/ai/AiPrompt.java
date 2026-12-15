package be.makerhub.ai;

import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.messages.Message;

/**
 * Tout ce qu'il faut pour un appel au modèle, quel que soit l'appelant (assistant ou rapport hebdomadaire).
 *
 * @param feature      fonctionnalité qui appelle l'IA, pour le suivi du coût
 * @param systemPrompt consignes système (rôle, règles, format)
 * @param history      échanges précédents (messages utilisateur et assistant, texte seul) ; vide pour le rapport
 * @param userMessage  dernier message, toujours en fin de conversation (aucun pré-remplissage de la réponse)
 * @param tools        objet portant les méthodes @Tool proposées au modèle ; null = aucun outil (rapport)
 * @param toolContext  données transmises aux outils sans être montrées au modèle ; vide si aucun outil
 * @param username     utilisateur à l'origine de l'appel, pour le journal et le suivi du coût ; null pour une tâche planifiée
 *
 * Aucun fournisseur ici : AiClient appelle toujours le fournisseur effectif, choisi par le responsable dans les
 * paramètres de gestion (AppSettingsService.effectiveAiProvider).
 */
public record AiPrompt(
        AiFeature feature,
        String systemPrompt,
        List<Message> history,
        String userMessage,
        Object tools,
        Map<String, Object> toolContext,
        String username) {
}
