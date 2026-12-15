package be.makerhub.ai;

import be.makerhub.user.Role;

/**
 * Un cas du jeu de référence : une question posée à l'assistant, par un utilisateur d'un rôle donné
 * (magasinier si rien n'est précisé), et ce que l'on attend de la réponse.
 */
record GoldenCase(String id, String category, String question, Role role, GoldenExpectations expect) {

    GoldenCase {
        role = role == null ? Role.MAGASINIER : role;
        expect = expect == null ? GoldenExpectations.NONE : expect;
    }

    /** Compte de démonstration utilisé pour poser la question (données du seed). */
    String username() {
        return role == Role.RESPONSABLE ? "responsable" : "magasinier";
    }

    /** Pour les noms de cas dans le rapport des tests paramétrés. */
    @Override
    public String toString() {
        return id;
    }
}
