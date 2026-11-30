package be.makerhub.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configuration de l'IA telle qu'elle est lue au démarrage : fournisseur choisi (AI_PROVIDER), modèle,
 * et présence d'une clé API. L'IA est « configurée » si le fournisseur est connu ET si sa clé est renseignée.
 *
 * Pourquoi vérifier nous-mêmes : Spring AI démarre sans contrôler la clé (la valeur par défaut « not-set »
 * passe), l'erreur n'arriverait qu'au premier appel. En la détectant avant, l'assistant répond tout de suite
 * « non configuré » (503) sans appel réseau, et le reste de l'application fonctionne normalement.
 * La clé elle-même n'est jamais conservée ni journalisée : seul le fait qu'elle soit présente compte.
 */
@Component
public class AiStatus {

    /** Valeurs de spring.ai.model.chat reconnues par Spring AI 2.0.1 (SpringAIModels). */
    static final String ANTHROPIC = "anthropic";
    static final String GOOGLE_GEN_AI = "google-genai";

    /** Valeur par défaut des clés dans application.yaml : « pas de clé ». */
    static final String KEY_NOT_SET = "not-set";

    private static final Logger log = LoggerFactory.getLogger(AiStatus.class);

    private final String provider;
    private final String model;
    private final boolean configured;

    public AiStatus(@Value("${spring.ai.model.chat:}") String provider,
                    @Value("${spring.ai.anthropic.api-key:}") String anthropicApiKey,
                    @Value("${spring.ai.anthropic.chat.model:}") String anthropicModel,
                    @Value("${spring.ai.google.genai.api-key:}") String geminiApiKey,
                    @Value("${spring.ai.google.genai.chat.model:}") String geminiModel) {
        this.provider = provider;
        this.model = switch (provider) {
            case ANTHROPIC -> anthropicModel;
            case GOOGLE_GEN_AI -> geminiModel;
            default -> "";
        };
        this.configured = switch (provider) {
            case ANTHROPIC -> hasKey(anthropicApiKey);
            case GOOGLE_GEN_AI -> hasKey(geminiApiKey);
            default -> false;
        };
        logStatus();
    }

    /** L'assistant et le rapport peuvent appeler le modèle. */
    public boolean isConfigured() {
        return configured;
    }

    /** Fournisseur choisi (valeur de AI_PROVIDER), affiché même s'il est inconnu. */
    public String provider() {
        return provider;
    }

    /** Modèle du fournisseur choisi ; vide si le fournisseur est inconnu. */
    public String model() {
        return model;
    }

    private static boolean hasKey(String apiKey) {
        return apiKey != null && !apiKey.isBlank() && !KEY_NOT_SET.equals(apiKey.strip());
    }

    /** Une ligne au démarrage pour comprendre tout de suite pourquoi l'assistant répondrait « non configuré ». */
    private void logStatus() {
        if (!ANTHROPIC.equals(provider) && !GOOGLE_GEN_AI.equals(provider)) {
            log.warn("Assistant IA non configuré : fournisseur inconnu « {} » (AI_PROVIDER doit valoir {} ou {})",
                    provider, ANTHROPIC, GOOGLE_GEN_AI);
        } else if (!configured) {
            log.info("Assistant IA non configuré : aucune clé API pour le fournisseur {}", provider);
        } else {
            log.info("Assistant IA configuré : fournisseur {}, modèle {}", provider, model);
        }
    }
}
