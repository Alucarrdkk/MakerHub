package be.makerhub.common;

/**
 * Levée quand une demande est valide mais viole une règle métier
 * (ex. nom d'utilisateur déjà pris) ; traduite en 409 Conflict par le GlobalExceptionHandler.
 */
public class BusinessRuleException extends RuntimeException {

    public BusinessRuleException(String message) {
        super(message);
    }
}
