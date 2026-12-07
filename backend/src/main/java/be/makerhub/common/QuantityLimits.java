package be.makerhub.common;

/**
 * Borne haute commune à toutes les quantités saisies (mouvement de stock, ligne de bon, réception, seuil
 * minimum et conditionnement d'un produit) : une seule définition pour que toutes les saisies se comportent
 * de la même façon.
 *
 * Pourquoi une borne : les quantités sont stockées dans des colonnes INTEGER (au plus ~2,1 milliards) et
 * entrent dans des calculs (stock après mouvement, quantité proposée) ; une valeur démesurée ferait déborder
 * ces calculs. Un million reste très au-delà des besoins d'un atelier.
 */
public final class QuantityLimits {

    /** Utilisable dans les annotations (@Max) car c'est une constante de compilation. */
    public static final int MAX_QUANTITY = 1_000_000;

    private QuantityLimits() {
    }
}
