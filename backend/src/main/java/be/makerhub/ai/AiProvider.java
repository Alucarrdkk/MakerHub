package be.makerhub.ai;

import java.util.Arrays;
import java.util.Optional;

/**
 * Fournisseurs d'IA pris en charge. Les deux modèles existent en même temps ; celui qui répond à toute
 * l'application (assistant et rapport hebdomadaire) est choisi par le responsable dans les paramètres de gestion
 * (AppSettingsService.effectiveAiProvider). AI_PROVIDER ne désigne que le fournisseur par défaut, tant qu'aucun
 * choix n'est enregistré ou si le fournisseur choisi n'a plus de clé.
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
     * @param apiKeyVariable variable du fichier .env qui porte la clé, citée quand le fournisseur ne peut pas être choisi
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

    /** Identifiants acceptés, pour les messages d'erreur : « anthropic (Claude) ou google-genai (Gemini) ». */
    public static String acceptedIds() {
        return String.join(" ou ", Arrays.stream(values())
                .map(provider -> provider.id + " (" + provider.label + ")")
                .toList());
    }
}
