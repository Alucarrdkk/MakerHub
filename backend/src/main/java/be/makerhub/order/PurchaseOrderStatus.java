package be.makerhub.order;

import java.util.Set;

/**
 * Étapes de la vie d'un bon de commande (mêmes valeurs que le CHECK des migrations V4, V5 et V8).
 *
 * Transitions autorisées, contrôlées par PurchaseOrder :
 * DRAFT → VALIDATED (validation directe : total ≤ seuil d'approbation, ou validation par un responsable),
 * DRAFT → PENDING_APPROVAL (soumission : total > seuil) → VALIDATED (approbation)
 *                                                       → DRAFT (refus avec motif, ou retrait de la demande),
 * VALIDATED → (PARTIALLY_RECEIVED →) RECEIVED par les réceptions,
 * VALIDATED → CANCELLED tant que rien n'a été reçu,
 * PARTIALLY_RECEIVED → CLOSED quand le reste ne sera jamais livré.
 */
public enum PurchaseOrderStatus {

    /** Brouillon : seul état où le bon peut être modifié ou supprimé. */
    DRAFT("brouillon"),

    /**
     * Soumis à l'approbation d'un responsable (montant au-delà du seuil). Plus modifiable : pour le corriger,
     * le magasinier retire sa demande. Pas encore envoyé au fournisseur : ni attendu, ni exportable.
     */
    PENDING_APPROVAL("à approuver"),

    /** Validé et envoyé au fournisseur : on attend la livraison. */
    VALIDATED("validé"),

    /** Une partie seulement a été livrée : on attend encore le reste. */
    PARTIALLY_RECEIVED("partiellement reçu"),

    /** Tout a été livré. */
    RECEIVED("reçu"),

    /** Annulé avant toute réception. */
    CANCELLED("annulé"),

    /** Soldé : partiellement reçu, le reste ne sera jamais livré. Plus rien n'est attendu. */
    CLOSED("soldé");

    /**
     * Statuts dont la marchandise est attendue : leurs quantités restant à livrer comptent
     * comme « déjà en commande », ce sont les seuls bons qui peuvent être en retard,
     * et les seuls qui peuvent être réceptionnés.
     * CLOSED n'en fait volontairement pas partie : le reliquat d'un bon soldé n'arrivera plus.
     */
    public static final Set<PurchaseOrderStatus> AWAITING_DELIVERY = Set.of(VALIDATED, PARTIALLY_RECEIVED);

    /**
     * Statuts dont le PDF peut être produit : le bon a été validé et n'est pas annulé.
     * Un brouillon peut encore changer ; un bon annulé ne doit pas être envoyé au fournisseur.
     * Un bon soldé reste exportable : c'est un document de l'historique des achats.
     */
    public static final Set<PurchaseOrderStatus> EXPORTABLE = Set.of(VALIDATED, PARTIALLY_RECEIVED, RECEIVED, CLOSED);

    /**
     * Bons « en préparation », pas encore envoyés au fournisseur : leurs produits sont déjà prévus.
     * Les propositions automatiques ignorent ces produits (sinon un produit d'un bon à approuver serait
     * proposé une seconde fois) ; seul un DRAFT est complété, un bon à approuver n'étant plus modifiable.
     */
    public static final Set<PurchaseOrderStatus> IN_PREPARATION = Set.of(DRAFT, PENDING_APPROVAL);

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
