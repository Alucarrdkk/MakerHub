package be.makerhub.order;

import java.util.Set;

/**
 * Étapes de la vie d'un bon de commande (mêmes valeurs que le CHECK de la migration V4).
 *
 * Transitions autorisées : DRAFT → VALIDATED → PARTIALLY_RECEIVED → RECEIVED (réception, étape 6),
 * et VALIDATED → CANCELLED tant que rien n'a été reçu. Elles sont contrôlées par PurchaseOrder.
 */
public enum PurchaseOrderStatus {

    /** Brouillon : seul état où le bon peut être modifié ou supprimé. */
    DRAFT("brouillon"),

    /** Validé et envoyé au fournisseur : on attend la livraison. */
    VALIDATED("validé"),

    /** Une partie seulement a été livrée : on attend encore le reste. */
    PARTIALLY_RECEIVED("partiellement reçu"),

    /** Tout a été livré. */
    RECEIVED("reçu"),

    /** Annulé avant toute réception. */
    CANCELLED("annulé");

    /**
     * Statuts dont la marchandise est attendue : leurs quantités restant à livrer comptent
     * comme « déjà en commande », et ce sont les seuls bons qui peuvent être en retard.
     */
    public static final Set<PurchaseOrderStatus> AWAITING_DELIVERY = Set.of(VALIDATED, PARTIALLY_RECEIVED);

    /**
     * Statuts dont le PDF peut être produit : le bon a été validé et n'est pas annulé.
     * Un brouillon peut encore changer ; un bon annulé ne doit pas être envoyé au fournisseur.
     */
    public static final Set<PurchaseOrderStatus> EXPORTABLE = Set.of(VALIDATED, PARTIALLY_RECEIVED, RECEIVED);

    // Libellé français, utilisé dans les messages d'erreur
    private final String label;

    PurchaseOrderStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean isAwaitingDelivery() {
        return AWAITING_DELIVERY.contains(this);
    }

    public boolean isExportable() {
        return EXPORTABLE.contains(this);
    }
}
