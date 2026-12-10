package be.makerhub.ai.tool;

import java.util.List;

/**
 * Libellés des données consultées par l'assistant, un par outil : affichés sous la réponse (« Sources ») et
 * relevés par l'évaluation de l'assistant (golden dataset) pour vérifier quels outils ont été appelés.
 * Regroupés ici pour qu'un libellé change en un seul endroit.
 */
public final class SourceLabels {

    public static final String STOCK_OVERVIEW = "Vue d'ensemble du stock";
    public static final String PRODUCT_SEARCH = "Recherche de produits";
    public static final String SUPPLIER_SEARCH = "Recherche de fournisseurs";
    public static final String PRODUCTS_TO_ORDER = "Produits à commander";
    public static final String PRODUCT_DETAIL = "Détail d'un produit";
    public static final String STOCK_MOVEMENTS = "Mouvements de stock";
    public static final String OPEN_ORDERS = "Bons de commande en cours";
    public static final String ORDER_DETAIL = "Détail d'un bon de commande";
    public static final String DRAFT_PREPARATION = "Préparation d'un brouillon";

    /** Tous les libellés, dans l'ordre des outils. */
    public static final List<String> ALL = List.of(STOCK_OVERVIEW, PRODUCT_SEARCH, SUPPLIER_SEARCH, PRODUCTS_TO_ORDER,
            PRODUCT_DETAIL, STOCK_MOVEMENTS, OPEN_ORDERS, ORDER_DETAIL, DRAFT_PREPARATION);

    private SourceLabels() {
    }
}
