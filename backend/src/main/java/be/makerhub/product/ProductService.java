package be.makerhub.product;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.order.PurchaseOrderLineRepository;
import be.makerhub.product.dto.ProductRequest;
import be.makerhub.product.dto.ProductResponse;
import be.makerhub.stock.StockMovementRepository;
import be.makerhub.supplier.Supplier;
import be.makerhub.supplier.SupplierService;

/**
 * Règles métier du catalogue : référence (sku) unique sans tenir compte de la casse, fournisseur existant,
 * et stock jamais modifié ici (il ne change que par un mouvement de stock).
 */
@Service
@Transactional(readOnly = true)
public class ProductService {

    private final ProductRepository productRepository;
    private final SupplierService supplierService;
    private final StockMovementRepository stockMovementRepository;
    private final PurchaseOrderLineRepository purchaseOrderLineRepository;

    public ProductService(ProductRepository productRepository, SupplierService supplierService,
                          StockMovementRepository stockMovementRepository,
                          PurchaseOrderLineRepository purchaseOrderLineRepository) {
        this.productRepository = productRepository;
        this.supplierService = supplierService;
        this.stockMovementRepository = stockMovementRepository;
        this.purchaseOrderLineRepository = purchaseOrderLineRepository;
    }

    /** Liste triée par nom ; si un texte est fourni, ne garde que les produits dont la référence ou le nom le contient. */
    public List<ProductResponse> findAll(String search) {
        List<Product> products = (search == null || search.isBlank())
                ? productRepository.findAllByOrderByNameAsc()
                : productRepository.findBySkuContainingIgnoreCaseOrNameContainingIgnoreCaseOrderByNameAsc(
                        search.trim(), search.trim());
        return products.stream()
                .map(ProductMapper::toResponse)
                .toList();
    }

    public ProductResponse findById(Long id) {
        return ProductMapper.toResponse(getProduct(id));
    }

    /** Crée un produit ; son stock démarre à 0 (fixé par le constructeur de Product). */
    @Transactional
    public ProductResponse create(ProductRequest request) {
        ProductRequest data = normalize(request);
        if (productRepository.existsBySkuIgnoreCase(data.sku())) {
            throw duplicateSku();
        }
        Supplier supplier = supplierService.getSupplier(data.supplierId());
        Product product = new Product(
                data.sku(),
                data.name(),
                data.unit(),
                data.minThreshold(),
                data.packSize(),
                data.unitPrice(),
                VatRate.ofPercent(data.vatRate()),
                data.leadTimeDays(),
                supplier);
        return ProductMapper.toResponse(productRepository.save(product));
    }

    /** Modifie la fiche d'un produit ; le stock actuel reste inchangé. */
    @Transactional
    public ProductResponse update(Long id, ProductRequest request) {
        ProductRequest data = normalize(request);
        Product product = getProduct(id);
        // On exclut le produit modifié : garder sa propre référence n'est pas un doublon
        if (productRepository.existsBySkuIgnoreCaseAndIdNot(data.sku(), id)) {
            throw duplicateSku();
        }
        product.setSku(data.sku());
        product.setName(data.name());
        product.setUnit(data.unit());
        product.setMinThreshold(data.minThreshold());
        product.setPackSize(data.packSize());
        product.setUnitPrice(data.unitPrice());
        // Les bons existants gardent le taux copié dans leurs lignes : seul le catalogue change
        product.setVatRate(VatRate.ofPercent(data.vatRate()));
        // Prévisions et propositions suivent aussitôt ; un bon déjà validé garde sa livraison prévue (PurchaseOrder)
        product.setLeadTimeDays(data.leadTimeDays());
        product.setSupplier(supplierService.getSupplier(data.supplierId()));
        // Pas besoin de save() : l'entité est suivie par JPA et sera mise à jour à la fin de la transaction
        return ProductMapper.toResponse(product);
    }

    /**
     * Supprime un produit. Les clés étrangères refuseraient de toute façon la suppression s'il a des
     * mouvements ou s'il figure dans un bon de commande, mais on vérifie d'abord pour renvoyer un message
     * clair plutôt qu'une erreur SQL générique. L'historique des mouvements et des commandes n'est jamais effacé.
     */
    @Transactional
    public void delete(Long id) {
        Product product = getProduct(id);
        if (stockMovementRepository.existsByProductId(id)) {
            throw new BusinessRuleException("Ce produit a des mouvements de stock : il ne peut pas être supprimé");
        }
        if (purchaseOrderLineRepository.existsByProductId(id)) {
            throw new BusinessRuleException("Ce produit figure dans des bons de commande : il ne peut pas être supprimé");
        }
        productRepository.delete(product);
    }

    /** Utilisé aussi par StockMovementService pour retrouver le produit d'un mouvement. */
    public Product getProduct(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Produit introuvable (id " + id + ")"));
    }

    /**
     * Retire les espaces autour des textes, à un seul endroit, AVANT la vérification d'unicité
     * et l'enregistrement : sans cela, un simple espace final (« FIL-PLA-BLK ») contournerait le contrôle des doublons.
     */
    private static ProductRequest normalize(ProductRequest request) {
        return new ProductRequest(
                request.sku().strip(),
                request.name().strip(),
                request.unit().strip(),
                request.minThreshold(),
                request.packSize(),
                request.unitPrice(),
                request.vatRate(),
                request.leadTimeDays(),
                request.supplierId());
    }

    private static BusinessRuleException duplicateSku() {
        return new BusinessRuleException("Un produit porte déjà cette référence");
    }
}
