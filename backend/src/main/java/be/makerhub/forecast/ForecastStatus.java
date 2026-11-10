package be.makerhub.forecast;

/**
 * Niveau d'urgence d'un produit, déclaré du PLUS GRAVE au MOINS GRAVE : l'ordre de déclaration
 * sert directement au tri de la liste des prévisions (les produits les plus urgents en premier).
 */
public enum ForecastStatus {

    /** Stock à 0 : le produit manque déjà. */
    OUT_OF_STOCK,

    /** La rupture arrivera avant la livraison la plus rapide possible, même en commandant aujourd'hui. */
    CRITICAL,

    /** Il faut commander maintenant : stock au seuil minimum (ou en dessous), ou rupture proche du délai de livraison. */
    TO_ORDER,

    /** Aucune action nécessaire pour l'instant. */
    OK
}
