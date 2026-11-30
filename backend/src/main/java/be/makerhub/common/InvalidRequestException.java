package be.makerhub.common;

/**
 * Levée quand une demande est mal formée d'une façon que les annotations de validation ne peuvent pas
 * exprimer (ex. historique de conversation qui n'alterne pas utilisateur / assistant) ;
 * traduite en 400 Bad Request par le GlobalExceptionHandler, avec ce message.
 */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
