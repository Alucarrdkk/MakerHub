package be.makerhub.notification;

/**
 * Nature d'une notification (mêmes valeurs que le CHECK des migrations V6 et V8).
 * Les trois premiers types sont visibles par tous ; ceux du circuit d'approbation visent un seul rôle.
 */
public enum NotificationType {

    /** Une sortie de stock a fait passer le produit d'au-dessus du seuil minimum à « au seuil ou en dessous ». */
    THRESHOLD_REACHED,

    /** Rupture prévue avant la livraison la plus rapide possible (statut CRITICAL), ou stock déjà à 0. */
    STOCKOUT_FORECAST,

    /** Bon de commande attendu dont la date de livraison prévue est dépassée. */
    LATE_DELIVERY,

    /** Un bon a été soumis à approbation : destinée aux responsables. */
    APPROVAL_REQUESTED,

    /** Un bon soumis a été approuvé : destinée aux magasiniers. */
    ORDER_APPROVED,

    /** Un bon soumis a été refusé (motif dans le bon) : destinée aux magasiniers. */
    ORDER_REJECTED
}
