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
 * Pas de choix du fournisseur d'IA ici : c'est une décision de gestion, prise par le responsable dans les
 * paramètres (à qui l'on envoie les données de l'entreprise, ce que l'on paie). Un ancien client qui enverrait
 * encore « provider » n'est pas refusé : Jackson ignore les propriétés inconnues (réglage de Spring Boot).
 */
public record AssistantChatRequest(
        @NotBlank(message = "La question ne peut pas être vide")
        @Size(max = 2000, message = "La question ne peut pas dépasser 2000 caractères")
        String message,

        // 10 messages = 5 échanges : assez pour une question de suivi, en gardant un coût par question borné
        @Size(max = 10, message = "L'historique ne peut pas dépasser 10 messages")
        List<@NotNull(message = "Un message de l'historique est vide") @Valid AssistantChatMessage> history) {
}
