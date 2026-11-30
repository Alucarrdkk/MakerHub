package be.makerhub.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Message déjà échangé, renvoyé par le frontend pour donner le contexte de la question (texte seul).
 * Limité à 4 000 caractères : le frontend tronque les réponses plus longues avant de les renvoyer.
 */
public record AssistantChatMessage(
        @NotNull(message = "Le rôle du message est obligatoire")
        AssistantRole role,

        @NotBlank(message = "Le message ne peut pas être vide")
        @Size(max = 4000, message = "Un message de l'historique ne peut pas dépasser 4000 caractères")
        String content) {
}
