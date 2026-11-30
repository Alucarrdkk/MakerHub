package be.makerhub.supplier;

import static be.makerhub.common.TextNormalizer.blankToNull;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.order.PurchaseOrderRepository;
import be.makerhub.product.ProductRepository;
import be.makerhub.supplier.dto.SupplierRequest;
import be.makerhub.supplier.dto.SupplierResponse;

/**
 * Règles métier de la gestion des fournisseurs : nom unique (sans tenir compte de la casse ni des
 * espaces autour), suppression interdite tant que des produits ou des bons de commande y sont rattachés.
 */
@Service
@Transactional(readOnly = true)
public class SupplierService {

    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;

    public SupplierService(SupplierRepository supplierRepository, ProductRepository productRepository,
                           PurchaseOrderRepository purchaseOrderRepository) {
        this.supplierRepository = supplierRepository;
        this.productRepository = productRepository;
        this.purchaseOrderRepository = purchaseOrderRepository;
    }

    public List<SupplierResponse> findAll() {
        return supplierRepository.findAllByOrderByNameAsc().stream()
                .map(SupplierMapper::toResponse)
                .toList();
    }

    /**
     * Fournisseurs dont le nom contient le texte (sans tenir compte de la casse ni des espaces autour),
     * triés par nom ; texte vide ou absent = tous. Sert à l'assistant IA, à qui l'on cite un fournisseur par son nom.
     */
    public List<SupplierResponse> search(String text) {
        String cleanText = blankToNull(text);
        if (cleanText == null) {
            return findAll();
        }
        return supplierRepository.findByNameContainingIgnoreCaseOrderByNameAsc(cleanText).stream()
                .map(SupplierMapper::toResponse)
                .toList();
    }

    public SupplierResponse findById(Long id) {
        return SupplierMapper.toResponse(getSupplier(id));
    }

    @Transactional
    public SupplierResponse create(SupplierRequest request) {
        SupplierRequest data = normalize(request);
        if (supplierRepository.existsByNameIgnoreCase(data.name())) {
            throw duplicateName();
        }
        Supplier supplier = new Supplier(data.name(), data.email(), data.phone(), data.leadTimeDays());
        return SupplierMapper.toResponse(supplierRepository.save(supplier));
    }

    @Transactional
    public SupplierResponse update(Long id, SupplierRequest request) {
        SupplierRequest data = normalize(request);
        Supplier supplier = getSupplier(id);
        // On exclut le fournisseur modifié : garder son propre nom n'est pas un doublon
        if (supplierRepository.existsByNameIgnoreCaseAndIdNot(data.name(), id)) {
            throw duplicateName();
        }
        supplier.setName(data.name());
        supplier.setEmail(data.email());
        supplier.setPhone(data.phone());
        supplier.setLeadTimeDays(data.leadTimeDays());
        // Pas besoin de save() : l'entité est suivie par JPA et sera mise à jour à la fin de la transaction
        return SupplierMapper.toResponse(supplier);
    }

    /**
     * Supprime un fournisseur. Les clés étrangères refuseraient de toute façon la suppression s'il a des
     * produits ou des bons de commande, mais on vérifie d'abord pour renvoyer un message clair plutôt
     * qu'une erreur SQL générique. L'historique des commandes n'est jamais effacé.
     */
    @Transactional
    public void delete(Long id) {
        Supplier supplier = getSupplier(id);
        if (productRepository.existsBySupplierId(id)) {
            throw new BusinessRuleException("Ce fournisseur est encore lié à des produits");
        }
        if (purchaseOrderRepository.existsBySupplierId(id)) {
            throw new BusinessRuleException("Ce fournisseur a des bons de commande : il ne peut pas être supprimé");
        }
        supplierRepository.delete(supplier);
    }

    /** Utilisé aussi par ProductService pour rattacher un produit à son fournisseur. */
    public Supplier getSupplier(Long id) {
        return supplierRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Fournisseur introuvable (id " + id + ")"));
    }

    private static BusinessRuleException duplicateName() {
        return new BusinessRuleException("Un fournisseur porte déjà ce nom");
    }

    /**
     * Nettoie la saisie, à un seul endroit, AVANT la vérification d'unicité et l'enregistrement :
     * sans cela, un simple espace final (« Visserie Express ») contournerait le contrôle des doublons.
     * Un champ facultatif laissé vide est enregistré comme « non renseigné » (null).
     */
    private static SupplierRequest normalize(SupplierRequest request) {
        return new SupplierRequest(
                request.name().strip(),
                blankToNull(request.email()),
                blankToNull(request.phone()),
                request.leadTimeDays());
    }
}
