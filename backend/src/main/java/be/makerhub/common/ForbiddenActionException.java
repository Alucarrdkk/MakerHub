package be.makerhub.common;

/**
 * Levée quand une action est interdite à l'utilisateur connecté DANS CE CAS PRÉCIS, parce que la règle
 * dépend des données (ex. un magasinier qui valide un bon au-delà du seuil d'approbation) ;
 * traduite en 403 Forbidden par le GlobalExceptionHandler, avec ce message français.
 *
 * Les routes qu'un rôle ne peut JAMAIS appeler sont, elles, refusées plus tôt par SecurityConfig :
 * cette exception ne sert qu'aux règles que la configuration de sécurité ne peut pas voir (elle ne connaît
 * que l'URL). Ce n'est pas une BusinessRuleException (409) : la même requête réussirait pour un responsable,
 * c'est donc une question de droits.
 */
public class ForbiddenActionException extends RuntimeException {

    public ForbiddenActionException(String message) {
        super(message);
    }
}
