package be.makerhub.common;

/**
 * Valeur d'un champ refusée par un service, pour une règle que Bean Validation ne peut pas exprimer parce
 * qu'elle dépend de l'état du serveur (ex. fournisseur d'IA sans clé API). Traduite en 400 par le
 * GlobalExceptionHandler AU MÊME FORMAT qu'une erreur de @Valid (fieldErrors) : le formulaire affiche le message
 * sous le champ concerné, sans distinguer d'où vient le refus.
 */
public class InvalidFieldException extends RuntimeException {

    private final String field;

    /**
     * @param field   nom du champ dans le JSON de la requête (clé de fieldErrors)
     * @param message message français affiché sous ce champ
     */
    public InvalidFieldException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
