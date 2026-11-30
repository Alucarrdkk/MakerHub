package be.makerhub.ai.dto;

/**
 * État de l'assistant pour l'interface : configured = false si la clé API du fournisseur choisi manque
 * ou si le fournisseur est inconnu. provider et model restent renseignés pour l'affichage.
 */
public record AssistantStatusResponse(boolean configured, String provider, String model) {
}
