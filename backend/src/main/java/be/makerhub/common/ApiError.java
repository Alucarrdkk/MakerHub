package be.makerhub.common;

import java.util.Map;

/**
 * Format unique des réponses d'erreur de l'API, pour que le frontend n'ait qu'un seul cas à gérer.
 *
 * @param status      code HTTP (repris dans le corps pour faciliter l'affichage côté front)
 * @param message     message lisible par l'utilisateur, en français
 * @param fieldErrors erreurs par champ (uniquement pour les erreurs de validation, sinon null)
 */
public record ApiError(int status, String message, Map<String, String> fieldErrors) {

    public ApiError(int status, String message) {
        this(status, message, null);
    }
}
