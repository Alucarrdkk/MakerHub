package be.makerhub.ai.dto;

/**
 * Un fournisseur d'IA proposé dans le sélecteur de la page de l'assistant.
 *
 * @param id         identifiant à renvoyer dans AssistantChatRequest.provider (« anthropic », « google-genai »)
 * @param label      nom affiché (« Claude », « Gemini »)
 * @param model      modèle configuré pour ce fournisseur
 * @param configured vrai si sa clé API est renseignée ; sinon le choisir renvoie 503
 */
public record AssistantProviderStatus(String id, String label, String model, boolean configured) {
}
