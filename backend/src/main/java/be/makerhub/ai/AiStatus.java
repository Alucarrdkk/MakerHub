package be.makerhub.ai;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configuration de l'IA telle qu'elle est lue au démarrage : pour CHAQUE fournisseur (Claude, Gemini), son modèle
 * et la présence de sa clé API ; puis le fournisseur par défaut, utilisé quand l'utilisateur n'en choisit pas
 * (et toujours pour le rapport hebdomadaire).
 *
 * Fournisseur par défaut : AI_PROVIDER s'il a une clé ; sinon le premier fournisseur qui en a une (Claude puis
 * Gemini) ; sinon AI_PROVIDER tel quel, et l'IA est « non configurée ».
 *
 * Pourquoi vérifier nous-mêmes : Spring AI démarre sans contrôler la clé (la valeur par défaut « not-set »
 * passe), l'erreur n'arriverait qu'au premier appel. En la détectant avant, l'assistant répond tout de suite
 * « non configuré » (503) sans appel réseau, et le reste de l'application fonctionne normalement.
 * La clé elle-même n'est jamais conservée ni journalisée : seul le fait qu'elle soit présente compte.
 */
@Component
public class AiStatus {

    /** Valeur par défaut des clés dans application.yaml : « pas de clé ». */
    static final String KEY_NOT_SET = "not-set";

    private static final Logger log = LoggerFactory.getLogger(AiStatus.class);

    /** Un état par fournisseur, dans l'ordre de AiProvider (ordre d'affichage). */
    private final List<AiProviderStatus> providers;

    /** Valeur de AI_PROVIDER, gardée telle quelle pour l'affichage quand aucun fournisseur n'est configuré. */
    private final String requestedDefault;

    /** Fournisseur par défaut ; vide seulement si AI_PROVIDER est inconnu et qu'aucun fournisseur n'a de clé. */
    private final Optional<AiProvider> defaultProvider;

    public AiStatus(@Value("${app.ai.default-provider:}") String requestedDefault,
                    @Value("${spring.ai.anthropic.api-key:}") String anthropicApiKey,
                    @Value("${spring.ai.anthropic.chat.model:}") String anthropicModel,
                    @Value("${spring.ai.google.genai.api-key:}") String geminiApiKey,
                    @Value("${spring.ai.google.genai.chat.model:}") String geminiModel) {
        this.requestedDefault = requestedDefault;
        this.providers = List.of(
                new AiProviderStatus(AiProvider.ANTHROPIC, anthropicModel, hasKey(anthropicApiKey)),
                new AiProviderStatus(AiProvider.GOOGLE_GEN_AI, geminiModel, hasKey(geminiApiKey)));
        this.defaultProvider = chooseDefault(AiProvider.fromId(requestedDefault));
        logStatus();
    }

    /** Au moins un fournisseur peut être appelé : l'assistant et le rapport sont disponibles. */
    public boolean isConfigured() {
        return providers.stream().anyMatch(AiProviderStatus::configured);
    }

    /** État de chaque fournisseur, Claude puis Gemini. */
    public List<AiProviderStatus> providers() {
        return providers;
    }

    public AiProviderStatus statusOf(AiProvider provider) {
        return providers.stream()
                .filter(status -> status.provider() == provider)
                .findFirst()
                .orElseThrow();
    }

    /**
     * Fournisseur utilisé quand aucun n'est choisi. Si au moins un fournisseur est configuré, il est
     * configuré lui aussi ; vide seulement si AI_PROVIDER est inconnu et qu'aucun fournisseur n'a de clé.
     */
    public Optional<AiProvider> defaultProvider() {
        return defaultProvider;
    }

    /** Identifiant du fournisseur par défaut à afficher ; la valeur brute de AI_PROVIDER s'il est inconnu. */
    public String defaultProviderId() {
        return defaultProvider.map(AiProvider::id).orElse(requestedDefault);
    }

    /** Modèle du fournisseur par défaut ; vide si ce fournisseur est inconnu. */
    public String defaultModel() {
        return defaultProvider.map(provider -> statusOf(provider).model()).orElse("");
    }

    /** AI_PROVIDER s'il a une clé ; sinon le premier fournisseur qui en a une ; sinon AI_PROVIDER tel quel. */
    private Optional<AiProvider> chooseDefault(Optional<AiProvider> requested) {
        if (requested.isPresent() && statusOf(requested.get()).configured()) {
            return requested;
        }
        return providers.stream()
                .filter(AiProviderStatus::configured)
                .map(AiProviderStatus::provider)
                .findFirst()
                .or(() -> requested);
    }

    /** Clé utilisable : ni absente, ni vide, ni « not-set ». Partagée avec AiConfig (client Gemini). */
    static boolean hasKey(String apiKey) {
        return apiKey != null && !apiKey.isBlank() && !KEY_NOT_SET.equals(apiKey.strip());
    }

    /** Quelques lignes au démarrage pour comprendre tout de suite quel fournisseur répondra, et pourquoi. */
    private void logStatus() {
        if (AiProvider.fromId(requestedDefault).isEmpty()) {
            log.warn("AI_PROVIDER inconnu « {} » : valeurs possibles {}", requestedDefault, AiProvider.acceptedIds());
        }
        for (AiProviderStatus status : providers) {
            log.info("Fournisseur d'IA {} : modèle {}, {}", status.provider().label(), status.model(),
                    status.configured() ? "configuré" : "non configuré (aucune clé API)");
        }
        if (isConfigured()) {
            log.info("Assistant IA configuré : fournisseur par défaut {}, modèle {}",
                    defaultProviderId(), defaultModel());
        } else {
            log.info("Assistant IA non configuré : aucune clé API renseignée");
        }
    }
}
