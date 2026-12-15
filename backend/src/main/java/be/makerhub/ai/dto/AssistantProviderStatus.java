package be.makerhub.ai.dto;

/**
 * Un fournisseur d'IA proposé par le réglage « fournisseur d'IA » de la page Paramètres.
 *
 * @param id         identifiant à envoyer dans AppSettingsRequest.aiProvider (« anthropic », « google-genai »)
 * @param label      nom affiché (« Claude », « Gemini »)
 * @param model      modèle configuré pour ce fournisseur
 * @param configured vrai si sa clé API est renseignée ; sinon le choisir dans les paramètres renvoie 400
 */
public record AssistantProviderStatus(String id, String label, String model, boolean configured) {
}
