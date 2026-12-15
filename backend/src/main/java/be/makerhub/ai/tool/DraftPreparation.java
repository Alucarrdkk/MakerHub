package be.makerhub.ai.tool;

import java.math.BigDecimal;
import java.util.List;

/**
 * Résultat de l'outil prepareDraftOrder. prepared = false quand aucun produit du fournisseur n'est à ajouter :
 * reference, addedLineCount, lineCount et totalAmount sont alors vides (null ou 0), et lines est une liste vide.
 *
 * @param addedLineCount lignes ajoutées par cette préparation
 * @param lineCount      nombre total de lignes du brouillon (il a pu être complété)
 * @param lines          lignes du brouillon, bornées : sans elles, l'assistant ne pourrait pas citer les quantités (ses
 *                       consignes lui interdisent tout chiffre qui ne vient pas d'un outil)
 * @param message        phrase à transmettre à l'utilisateur
 */
public record DraftPreparation(
        boolean prepared,
        String reference,
        String supplierName,
        int addedLineCount,
        int lineCount,
        BigDecimal totalAmount,
        List<DraftLine> lines,
        String message) {

    public record DraftLine(String sku, String name, String unit, int quantity) {
    }
}
