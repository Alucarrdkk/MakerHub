package be.makerhub.supplier;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.product.ProductRepository;
import be.makerhub.supplier.dto.SupplierRequest;
import be.makerhub.supplier.dto.SupplierResponse;

/**
 * Règles métier de la gestion des fournisseurs : nom unique (sans tenir compte de la casse ni des
 * espaces autour), suppression interdite tant que des produits y sont rattachés.
 */
@Service
@Transactional(readOnly = true)
public class SupplierService {

    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;

    public SupplierService(SupplierRepository supplierRepository, ProductRepository productRepository) {
        this.supplierRepository = supplierRepository;
        this.productRepository = productRepository;
    }

    public List<SupplierResponse> findAll() {
        return supplierRepository.findAllByOrderByNameAsc().stream()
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
     * Supprime un fournisseur. La clé étrangère refuserait de toute façon la suppression s'il a des produits,
     * mais on vérifie d'abord pour renvoyer un message clair plutôt qu'une erreur SQL générique.
     */
    @Transactional
    public void delete(Long id) {
        Supplier supplier = getSupplier(id);
        if (productRepository.existsBySupplierId(id)) {
            throw new BusinessRuleException("Ce fournisseur est encore lié à des produits");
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

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
