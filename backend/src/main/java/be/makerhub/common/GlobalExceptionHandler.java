package be.makerhub.common;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import be.makerhub.ai.AiException;

/**
 * Point unique de traduction des exceptions en réponses HTTP au format {@link ApiError}.
 * Les services lèvent des exceptions métier ; ce sont ces méthodes qui choisissent le code HTTP,
 * ce qui garde les contrôleurs et les services libres de toute préoccupation HTTP.
 *
 * Spring choisit toujours le handler dont le type d'exception est le plus proche :
 * le handler générique {@link #handleUnexpected} ne sert donc qu'en dernier recours.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Message commun des erreurs par champ, qu'elles viennent de @Valid ou d'un service. */
    private static final String INVALID_DATA = "Données invalides";

    /** Échec de @Valid sur un corps de requête : on renvoie le message de chaque champ en erreur. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException exception) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            // putIfAbsent : si un champ viole plusieurs règles, on garde un seul message
            fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        ApiError body = new ApiError(HttpStatus.BAD_REQUEST.value(), INVALID_DATA, fieldErrors);
        return ResponseEntity.badRequest().body(body);
    }

    /** Champ refusé par un service : même réponse qu'un échec de @Valid, pour que le front n'ait qu'un cas. */
    @ExceptionHandler(InvalidFieldException.class)
    public ResponseEntity<ApiError> handleInvalidField(InvalidFieldException exception) {
        ApiError body = new ApiError(HttpStatus.BAD_REQUEST.value(), INVALID_DATA,
                Map.of(exception.getField(), exception.getMessage()));
        return ResponseEntity.badRequest().body(body);
    }

    /** JSON mal formé ou valeur impossible à convertir (ex. rôle inconnu). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableBody(HttpMessageNotReadableException exception) {
        return build(HttpStatus.BAD_REQUEST, "Requête invalide : le corps JSON est mal formé ou contient une valeur inconnue");
    }

    /** Paramètre d'URL du mauvais type, ex. /api/users/abc alors qu'un nombre est attendu. */
    @ExceptionHandler(TypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(TypeMismatchException exception) {
        return build(HttpStatus.BAD_REQUEST, "Requête invalide : paramètre « " + exception.getValue() + " » incorrect");
    }

    /** Demande mal formée détectée par un service (règle de forme que Bean Validation ne sait pas exprimer). */
    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ApiError> handleInvalidRequest(InvalidRequestException exception) {
        return build(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    /**
     * Échec d'un appel à l'IA (assistant, rapport hebdomadaire) : le message français est déjà prêt,
     * seul le code HTTP dépend de la raison.
     * 503 : IA non configurée (pas de clé) ; 422 : refus du modèle ou question trop vaste (trop d'outils,
     * budget de jetons épuisé en réflexion) ; 502 : erreur du fournisseur ; 504 : échéance dépassée.
     */
    @ExceptionHandler(AiException.class)
    public ResponseEntity<ApiError> handleAi(AiException exception) {
        HttpStatus status = switch (exception.getFailure()) {
            case NOT_CONFIGURED -> HttpStatus.SERVICE_UNAVAILABLE;
            case REFUSED, TOO_MANY_STEPS, TOO_COMPLEX -> HttpStatus.UNPROCESSABLE_CONTENT;
            case PROVIDER_ERROR -> HttpStatus.BAD_GATEWAY;
            case TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
        };
        return build(status, exception.getMessage());
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(ResourceNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(BusinessRuleException.class)
    public ResponseEntity<ApiError> handleBusinessRule(BusinessRuleException exception) {
        return build(HttpStatus.CONFLICT, exception.getMessage());
    }

    /**
     * Action refusée à ce rôle en fonction des données (ex. bon au-delà du seuil d'approbation) : 403 avec le
     * message précis de la règle, plus utile que le message générique des refus de route (SecurityErrorHandler).
     */
    @ExceptionHandler(ForbiddenActionException.class)
    public ResponseEntity<ApiError> handleForbiddenAction(ForbiddenActionException exception) {
        return build(HttpStatus.FORBIDDEN, exception.getMessage());
    }

    /**
     * Contrainte de la base violée (ex. deux créations simultanées du même username : les deux passent
     * la vérification du service, mais l'index UNIQUE refuse la seconde).
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataIntegrity(DataIntegrityViolationException exception) {
        return build(HttpStatus.CONFLICT, "Opération impossible : elle entre en conflit avec des données existantes");
    }

    /**
     * Verrou de la base impossible à obtenir, le plus souvent un interblocage (deadlock) que PostgreSQL a résolu
     * en annulant l'une des deux transactions. Rien n'a été enregistré : ce n'est pas une panne mais une
     * collision avec une autre opération simultanée, que l'utilisateur peut simplement relancer.
     * La classe mère couvre aussi ses sous-classes, dont CannotAcquireLockException (interblocage ou verrou
     * non obtenu, traduction par Spring des erreurs PostgreSQL correspondantes).
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleLockFailure(PessimisticLockingFailureException exception) {
        log.warn("Conflit de verrou en base : {}", exception.getMessage());
        return build(HttpStatus.CONFLICT, "L'opération est entrée en conflit avec une autre : réessayez");
    }

    /**
     * Mauvais identifiants au login. DaoAuthenticationProvider transforme aussi « utilisateur inconnu »
     * en BadCredentialsException : le message est donc le même dans les deux cas, pour ne pas révéler
     * quels noms d'utilisateur existent.
     */
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiError> handleBadCredentials(BadCredentialsException exception) {
        return build(HttpStatus.UNAUTHORIZED, "Identifiant ou mot de passe incorrect");
    }

    /**
     * Autres refus de Spring Security levés dans un contrôleur (ex. sécurité de méthode) : on les relance
     * pour que la chaîne de sécurité réponde elle-même 401 ou 403 (via SecurityErrorHandler),
     * au lieu que le handler générique ci-dessous les transforme en 500.
     */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    public void rethrowSecurityException(RuntimeException exception) {
        throw exception;
    }

    /**
     * Dernier recours : erreur imprévue → 500 sans détail technique pour le client, mais journalisée.
     * InternalAuthenticationServiceException (ex. base indisponible pendant le login) est listée
     * explicitement : c'est une AuthenticationException, mais une panne et non un mauvais mot de passe.
     */
    @ExceptionHandler({Exception.class, InternalAuthenticationServiceException.class})
    public ResponseEntity<ApiError> handleUnexpected(Exception exception) {
        // Les erreurs techniques de Spring MVC (route inconnue → 404, méthode non supportée → 405...)
        // connaissent déjà leur code HTTP : on conserve ce code s'il signale une erreur du client (4xx)
        if (exception instanceof ErrorResponse errorResponse && errorResponse.getStatusCode().is4xxClientError()) {
            HttpStatusCode status = errorResponse.getStatusCode();
            return ResponseEntity.status(status).body(new ApiError(status.value(), messageFor(status)));
        }
        log.error("Erreur inattendue", exception);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Erreur interne du serveur");
    }

    private static String messageFor(HttpStatusCode status) {
        if (status.value() == HttpStatus.NOT_FOUND.value()) {
            return "Ressource introuvable";
        }
        if (status.value() == HttpStatus.METHOD_NOT_ALLOWED.value()) {
            return "Méthode HTTP non autorisée pour cette adresse";
        }
        return "Requête invalide";
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(new ApiError(status.value(), message));
    }
}
