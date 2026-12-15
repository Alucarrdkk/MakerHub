package be.makerhub.common;

import org.springframework.data.domain.PageRequest;

/**
 * Règle de pagination commune à toutes les listes paginées de l'API (mouvements de stock, notifications,
 * bons de commande) : une seule définition, pour que toutes les listes se comportent de la même façon.
 */
public final class Pagination {

    /** Taille de page maximale : protège la base et le navigateur d'une demande démesurée. */
    public static final int MAX_PAGE_SIZE = 100;

    private Pagination() {
    }

    /**
     * Page demandée par le client. Les valeurs hors bornes sont ramenées dans l'intervalle permis plutôt
     * que refusées : page négative → première page (0), taille ramenée entre 1 et MAX_PAGE_SIZE.
     * Aucun tri n'est ajouté : chaque requête fixe le sien (ORDER BY), avec un départage par id.
     */
    public static PageRequest pageRequest(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
    }
}
