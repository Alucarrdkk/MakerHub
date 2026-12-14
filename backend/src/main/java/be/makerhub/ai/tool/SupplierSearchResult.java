package be.makerhub.ai.tool;

import java.util.List;

/**
 * Résultat de l'outil findSuppliers (liste bornée, totalCount = nombre total de correspondances).
 *
 * <p>usualLeadTimeDays est le délai HABITUEL du fournisseur (valeur proposée pour ses nouveaux produits). Le délai
 * d'un produit est porté par le produit lui-même et se lit avec getProductDetail : le nom du champ le rappelle au
 * modèle pour qu'il ne le cite pas comme délai d'un produit.
 */
public record SupplierSearchResult(int totalCount, List<SupplierMatch> suppliers) {

    public record SupplierMatch(Long id, String name, int usualLeadTimeDays) {
    }
}
