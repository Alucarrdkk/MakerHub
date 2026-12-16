package be.makerhub.ai.tool;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import be.makerhub.ai.tool.ProductsToOrderResult.ProductToOrder;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.order.OrderProposalService;
import be.makerhub.order.ProposalPreview;

/**
 * Liste des produits à réapprovisionner, partagée par deux portes d'accès : l'outil getProductsToOrder de
 * l'assistant (AssistantTools) et le serveur MCP (StockMcpTools). Un seul calcul pour les deux : un client
 * externe et l'assistant lisent donc exactement les mêmes chiffres, ceux de la page Prévisions.
 *
 * Lecture seule : l'aperçu des propositions calcule les quantités sans créer de brouillon.
 */
@Component
public class ProductsToOrderFinder {

    /** Nombre maximal de produits renvoyés (repris dans la description des outils de l'assistant et du serveur MCP). */
    public static final int MAX_PRODUCTS_TO_ORDER = 20;

    private final ForecastService forecastService;
    private final OrderProposalService orderProposalService;

    public ProductsToOrderFinder(ForecastService forecastService, OrderProposalService orderProposalService) {
        this.forecastService = forecastService;
        this.orderProposalService = orderProposalService;
    }

    /**
     * Produits dont la prévision n'est pas OK, du plus urgent au moins urgent, avec la quantité proposée par
     * Prévistock. Liste bornée à 20 produits ; totalCount et les totaux par statut comptent tous les produits trouvés.
     *
     * @param supplierId fournisseur dont on ne garde que les produits ; null = tous les fournisseurs
     */
    public ProductsToOrderResult find(Long supplierId) {
        Map<Long, ProposalPreview> previewByProduct = orderProposalService.previewProposals().stream()
                .collect(Collectors.toMap(ProposalPreview::productId, Function.identity()));
        // Les prévisions arrivent déjà dans l'ordre d'urgence ; l'aperçu apporte fournisseur et quantité proposée
        List<ProductToOrder> products = forecastService.findAll().stream()
                .filter(forecast -> forecast.status() != ForecastStatus.OK)
                .filter(forecast -> previewByProduct.containsKey(forecast.productId()))
                .map(forecast -> toProductToOrder(forecast, previewByProduct.get(forecast.productId())))
                .filter(product -> supplierId == null || supplierId.equals(product.supplierId()))
                .toList();
        return new ProductsToOrderResult(products.size(),
                countByStatus(products, ForecastStatus.OUT_OF_STOCK),
                countByStatus(products, ForecastStatus.CRITICAL),
                countByStatus(products, ForecastStatus.TO_ORDER),
                products.stream().limit(MAX_PRODUCTS_TO_ORDER).toList());
    }

    private static long countByStatus(List<ProductToOrder> products, ForecastStatus status) {
        String label = StatusLabels.of(status);
        return products.stream().filter(product -> product.status().equals(label)).count();
    }

    private static ProductToOrder toProductToOrder(ForecastResponse forecast, ProposalPreview preview) {
        return new ProductToOrder(
                forecast.productId(), forecast.sku(), forecast.name(), forecast.unit(),
                StatusLabels.of(forecast.status()), forecast.currentStock(), forecast.minThreshold(),
                forecast.averageDailyConsumption(), forecast.daysUntilStockout(),
                // Date au format AAAA-MM-JJ (LocalDate.toString) ; null si aucune consommation
                Objects.toString(forecast.estimatedStockoutDate(), null),
                preview.supplierId(), preview.supplierName(), forecast.leadTimeDays(),
                preview.quantityOnOrder(), preview.proposedQuantity(), preview.alreadyInDraft(),
                forecast.unusualConsumption());
    }
}
