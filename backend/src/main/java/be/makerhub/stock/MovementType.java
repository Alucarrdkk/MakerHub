package be.makerhub.stock;

/**
 * Sens d'un mouvement de stock. La quantité est toujours positive : c'est le type qui dit
 * si elle s'ajoute au stock (entrée) ou s'en retire (sortie).
 */
public enum MovementType {

    /** Entrée : réception fournisseur, retour, correction d'inventaire à la hausse. */
    IN,

    /** Sortie : consommation par l'atelier, perte, correction d'inventaire à la baisse. */
    OUT;

    /** Variation à appliquer au stock pour une quantité donnée (+quantité ou -quantité). */
    public int signedQuantity(int quantity) {
        return this == IN ? quantity : -quantity;
    }
}
