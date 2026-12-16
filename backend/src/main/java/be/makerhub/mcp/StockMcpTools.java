package be.makerhub.mcp;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import be.makerhub.ai.tool.ProductsToOrderFinder;
import be.makerhub.ai.tool.ProductsToOrderResult;

/**
 * Outils publiés par le serveur MCP de Prévistock, pour un client IA externe (Claude Desktop, Claude Code...).
 *
 * Un seul outil, en LECTURE : un client externe consulte les produits à commander, mais ne modifie rien.
 * Le calcul est celui de l'assistant intégré (ProductsToOrderFinder), il n'est pas dupliqué ici.
 * Pas de ToolContext : la requête MCP ne passe pas par AssistantService, il n'y a donc ni question en cours
 * ni « Données consultées » à relever ; l'utilisateur est déjà authentifié par son jeton JWT.
 */
@Component
public class StockMcpTools {

    private final ProductsToOrderFinder productsToOrderFinder;

    public StockMcpTools(ProductsToOrderFinder productsToOrderFinder) {
        this.productsToOrderFinder = productsToOrderFinder;
    }

    @Tool(description = "Lecture seule : liste des produits de l'entreprise à réapprovisionner (statut "
            + "« rupture », « critique » ou « à commander »), du plus urgent au moins urgent, avec le stock actuel, "
            + "la consommation moyenne par jour, la date de rupture estimée, la quantité déjà en commande et la "
            + "quantité proposée par Prévistock (arrondie au conditionnement ; 0 si le besoin est déjà couvert). "
            + "Renvoie au plus " + ProductsToOrderFinder.MAX_PRODUCTS_TO_ORDER + " produits ; totalCount donne le nombre total, "
            + "outOfStockCount, criticalCount et toOrderCount le détail par statut. Ne crée aucun bon de commande.")
    public ProductsToOrderResult getProductsToOrder(
            @ToolParam(required = false, description = "Identifiant du fournisseur, pour ne garder que ses produits "
                    + "(facultatif)") Long supplierId) {
        return productsToOrderFinder.find(supplierId);
    }
}
