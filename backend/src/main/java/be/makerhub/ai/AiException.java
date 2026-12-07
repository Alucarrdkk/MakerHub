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

    public AiFailure getFailure() {
        return failure;
    }
}
