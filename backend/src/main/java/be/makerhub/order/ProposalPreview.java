package be.makerhub.order;

/**
 * Proposition de commande calculée SANS être enregistrée (OrderProposalService.previewProposals) :
 * l'assistant IA et le rapport hebdomadaire montrent ainsi exactement la quantité que la génération proposerait.
 *
 * @param quantityOnOrder  quantité déjà commandée et pas encore livrée
 * @param proposedQuantity quantité proposée, multiple du conditionnement ; 0 si le besoin est déjà couvert
 * @param justification    explication chiffrée du calcul (même texte que celui enregistré avec une ligne proposée)
 * @param alreadyInDraft   le produit figure déjà dans un brouillon ou un bon à approuver : la génération
 *                         l'ignorerait (nom du champ conservé depuis l'étape 5)
 */
public record ProposalPreview(
        Long productId,
        String sku,
        String name,
        String unit,
        Long supplierId,
        String supplierName,
        long quantityOnOrder,
        int proposedQuantity,
        String justification,
        boolean alreadyInDraft) {
}
