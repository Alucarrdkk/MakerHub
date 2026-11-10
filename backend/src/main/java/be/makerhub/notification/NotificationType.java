package be.makerhub.notification;

/**
 * Nature d'une notification (mêmes valeurs que le CHECK de la migration V6).
 */
public enum NotificationType {

    /** Une sortie de stock a fait passer le produit d'au-dessus du seuil minimum à « au seuil ou en dessous ». */
    THRESHOLD_REACHED,

    /** Rupture prévue avant la livraison la plus rapide possible (statut CRITICAL), ou stock déjà à 0. */
    STOCKOUT_FORECAST,

    /** Bon de commande attendu dont la date de livraison prévue est dépassée. */
    LATE_DELIVERY
}
