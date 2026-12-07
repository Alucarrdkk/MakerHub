package be.makerhub.ai;

/**
 * Seule exception du module d'IA : toute erreur d'un appel au modèle (configuration, refus, fournisseur, délai)
 * est traduite en AiException par AiClient. Le message est déjà en français, prêt à afficher ;
 * le GlobalExceptionHandler choisit le code HTTP selon la raison (failure).
 */
public class AiException extends RuntimeException {

    private final AiFailure failure;

    public AiException(AiFailure failure) {
        super(failure.getMessage());
        this.failure = failure;
    }

    public AiException(AiFailure failure, Throwable cause) {
        super(failure.getMessage(), cause);
        this.failure = failure;
    }

    private AiException(AiFailure failure, String message) {
        super(message);
        this.failure = failure;
    }

    /**
     * Fournisseur choisi par l'utilisateur mais sans clé API, alors qu'un autre fournisseur est configuré :
     * le message le nomme, pour que l'utilisateur sache qu'il peut choisir l'autre. Même motif (503).
     */
    public static AiException providerNotConfigured(AiProvider provider) {
        return new AiException(AiFailure.NOT_CONFIGURED, provider.label() + " n'est pas configuré : clé API absente ("
                + provider.apiKeyVariable() + " dans le fichier .env). Choisissez un autre fournisseur.");
    }

    public AiFailure getFailure() {
        return failure;
    }
}
