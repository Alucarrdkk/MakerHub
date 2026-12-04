package be.makerhub.ai;

import java.util.Arrays;
import java.util.Optional;

/**
 * Fournisseurs d'IA pris en charge. Les deux modèles existent en même temps : l'utilisateur choisit le sien
 * question par question sur la page de l'assistant ; AI_PROVIDER ne désigne plus que le fournisseur par défaut.
 *
 * L'ordre de déclaration est l'ordre d'affichage (Claude puis Gemini) et l'ordre de repli quand le fournisseur
 * par défaut n'a pas de clé.
 */
public enum AiProvider {

    ANTHROPIC("anthropic", "Claude", "ANTHROPIC_API_KEY"),
    GOOGLE_GEN_AI("google-genai", "Gemini", "GEMINI_API_KEY");

    private final String id;
    private final String label;
    private final String apiKeyVariable;

    /**
     * @param id             identifiant échangé avec le frontend et accepté dans AI_PROVIDER (mêmes valeurs que
     *                       celles de Spring AI : SpringAIModels.ANTHROPIC, SpringAIModels.GOOGLE_GEN_AI)
     * @param label          nom affiché à l'utilisateur
     * @param apiKeyVariable variable du fichier .env qui porte la clé, citée dans le message « non configuré »
     */
    AiProvider(String id, String label, String apiKeyVariable) {
        this.id = id;
        this.label = label;
        this.apiKeyVariable = apiKeyVariable;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public String apiKeyVariable() {
        return apiKeyVariable;
    }

    /** Fournisseur correspondant à cet identifiant ; vide s'il est inconnu (ou null). */
    public static Optional<AiProvider> fromId(String id) {
        return Arrays.stream(values()).filter(provider -> provider.id.equals(id)).findFirst();
    }

    /** Liste des identifiants acceptés, pour les messages d'erreur (« anthropic, google-genai »). */
    public static String acceptedIds() {
        return String.join(", ", Arrays.stream(values()).map(AiProvider::id).toList());
    }
}
