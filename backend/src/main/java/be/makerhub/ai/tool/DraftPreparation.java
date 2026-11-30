package be.makerhub.ai.tool;

import java.math.BigDecimal;

/**
 * Résultat de l'outil prepareDraftOrder. prepared = false quand aucun produit du fournisseur n'est à ajouter :
 * reference, addedLineCount, lineCount et totalAmount sont alors vides (null ou 0).
 *
 * @param addedLineCount lignes ajoutées par cette préparation
 * @param lineCount      nombre total de lignes du brouillon (il a pu être complété)
 * @param message        phrase à transmettre à l'utilisateur
 */
public record DraftPreparation(
        boolean prepared,
        String reference,
        String supplierName,
        int addedLineCount,
        int lineCount,
        BigDecimal totalAmount,
        String message) {
}
