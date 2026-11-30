package be.makerhub.ai;

/**
 * Raisons pour lesquelles un appel au modèle d'IA n'aboutit pas, avec le message français affiché à
 * l'utilisateur. Le code HTTP correspondant est choisi par le GlobalExceptionHandler (503, 422, 502, 504).
 */
public enum AiFailure {

    /** Aucune clé API pour le fournisseur choisi, ou fournisseur inconnu : aucun appel n'est tenté. */
    NOT_CONFIGURED("L'assistant IA n'est pas configuré : renseignez la clé API du fournisseur choisi (AI_PROVIDER) "
            + "dans le fichier .env, puis redémarrez l'application."),

    /**
     * Le modèle a refusé de répondre (refus de Claude, filtre de sécurité de Gemini), ou n'a renvoyé aucun
     * morceau de réponse (refus de Claude sans texte, dont Spring AI perd la raison de fin).
     */
    REFUSED("L'assistant n'a pas pu répondre à cette demande. Reformulez-la en restant sur le stock, "
            + "les prévisions ou les commandes."),

    /** Limite d'appels d'outils atteinte pour une seule question. */
    TOO_MANY_STEPS("La question demande trop de recherches à la fois : précisez-la (un produit, un fournisseur ou un bon)."),

    /**
     * Limite de jetons atteinte avant le moindre mot de réponse : tout le budget est parti en réflexion.
     * La question est trop vaste pour une seule réponse, l'utilisateur doit la préciser.
     */
    TOO_COMPLEX("La question demande trop de travail en une fois : reformulez-la plus précisément."),

    /** Erreur du fournisseur : clé refusée, quota, panne, réseau, réponse vide. */
    PROVIDER_ERROR("Le service d'IA a renvoyé une erreur. Réessayez dans un instant ; si le problème persiste, "
            + "vérifiez la clé API."),

    /** Échéance globale dépassée. Un brouillon a pu être préparé juste avant : le message invite à vérifier. */
    TIMEOUT("L'assistant n'a pas répondu à temps. Réessayez avec une question plus précise. Si vous aviez demandé "
            + "un bon, vérifiez la liste des brouillons.");

    private final String message;

    AiFailure(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
