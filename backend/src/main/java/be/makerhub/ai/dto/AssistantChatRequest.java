package be.makerhub.ai.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Question posée à l'assistant, avec les derniers échanges de la conversation (le serveur ne garde rien :
 * c'est le frontend qui conserve la conversation). history est facultatif (null = conversation nouvelle) ;
 * sa forme (alternance utilisateur / assistant) est vérifiée par AssistantService.
 * provider est facultatif : « anthropic » (Claude) ou « google-genai » (Gemini) ; null = fournisseur par défaut.
 * Une valeur inconnue est refusée par AssistantService (400, avec la liste des valeurs possibles) : un simple
 * texte plutôt qu'une énumération, pour donner ce message clair au lieu de l'erreur générique de lecture du JSON.
 */
public record AssistantChatRequest(
        @NotBlank(message = "La question ne peut pas être vide")
        @Size(max = 2000, message = "La question ne peut pas dépasser 2000 caractères")
        String message,

        // 10 messages = 5 échanges : assez pour une question de suivi, en gardant un coût par question borné
        @Size(max = 10, message = "L'historique ne peut pas dépasser 10 messages")
        List<@NotNull(message = "Un message de l'historique est vide") @Valid AssistantChatMessage> history,

        String provider) {
}
