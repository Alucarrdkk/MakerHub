package be.makerhub.ai.tool;

import java.util.List;

/**
 * Résultat de l'outil findProducts. totalCount dit au modèle combien de produits correspondent,
 * même si la liste est bornée.
 */
public record ProductSearchResult(int totalCount, List<ProductMatch> products) {

    public record ProductMatch(
            Long id,
            String sku,
            String name,
            String unit,
            int currentStock,
            int minThreshold,
            String supplierName) {
    }
}
