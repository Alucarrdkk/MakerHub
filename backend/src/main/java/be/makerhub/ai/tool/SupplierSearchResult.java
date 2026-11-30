package be.makerhub.ai.tool;

import java.util.List;

/** Résultat de l'outil findSuppliers (liste bornée, totalCount = nombre total de correspondances). */
public record SupplierSearchResult(int totalCount, List<SupplierMatch> suppliers) {

    public record SupplierMatch(Long id, String name, int leadTimeDays) {
    }
}
