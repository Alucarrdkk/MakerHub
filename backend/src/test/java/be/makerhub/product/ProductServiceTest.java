package be.makerhub.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.order.PurchaseOrderLineRepository;
import be.makerhub.product.dto.ProductRequest;
import be.makerhub.product.dto.ProductResponse;
import be.makerhub.stock.StockMovementRepository;
import be.makerhub.supplier.Supplier;
import be.makerhub.supplier.SupplierService;

/**
 * Tests unitaires des règles métier de ProductService (repository et SupplierService simulés).
 */
@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    private static final Supplier SUPPLIER = new Supplier("Filaments Benelux", null, null, 4);

    @Mock
    private ProductRepository productRepository;

    @Mock
    private SupplierService supplierService;

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private PurchaseOrderLineRepository purchaseOrderLineRepository;

    @InjectMocks
    private ProductService productService;

    @Test
    void create_whenSkuAlreadyExistsWithSurroundingSpaces_throwsBusinessRuleException() {
        // Les espaces sont retirés avant la vérification : le doublon est bien détecté
        when(productRepository.existsBySkuIgnoreCase("FIL-PLA-BLK")).thenReturn(true);

        assertThatThrownBy(() -> productService.create(request(" FIL-PLA-BLK  ", 1L)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Un produit porte déjà cette référence");
        verify(productRepository, never()).save(any());
    }

    @Test
    void create_whenSupplierIsUnknown_throwsResourceNotFoundException() {
        when(productRepository.existsBySkuIgnoreCase("NEW-001")).thenReturn(false);
        when(supplierService.getSupplier(99L)).thenThrow(new ResourceNotFoundException("Fournisseur introuvable (id 99)"));

        assertThatThrownBy(() -> productService.create(request("NEW-001", 99L)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(productRepository, never()).save(any());
    }

    @Test
    void create_startsWithZeroStockAndStripsSpaces() {
        when(productRepository.existsBySkuIgnoreCase("NEW-001")).thenReturn(false);
        when(supplierService.getSupplier(1L)).thenReturn(SUPPLIER);
        when(productRepository.save(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ProductResponse response = productService.create(request(" NEW-001 ", 1L));

        assertThat(response.sku()).isEqualTo("NEW-001");
        assertThat(response.currentStock()).isZero();
        // Stock 0 et seuil 5 : le produit est immédiatement signalé à réapprovisionner
        assertThat(response.belowThreshold()).isTrue();
        assertThat(response.supplierName()).isEqualTo("Filaments Benelux");
        // Délai saisi (7 jours) conservé, même s'il diffère du délai habituel du fournisseur (4 jours)
        assertThat(response.leadTimeDays()).isEqualTo(7);
    }

    @Test
    void update_whenSkuBelongsToAnotherProduct_throwsBusinessRuleException() {
        Product product = new Product("OLD-001", "Ancien", "pièce", 5, 1, BigDecimal.ONE, VatRate.STANDARD, SUPPLIER.getLeadTimeDays(), SUPPLIER);
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(productRepository.existsBySkuIgnoreCaseAndIdNot("FIL-PLA-BLK", 1L)).thenReturn(true);

        assertThatThrownBy(() -> productService.update(1L, request("FIL-PLA-BLK", 1L)))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(product.getSku()).isEqualTo("OLD-001");
    }

    @Test
    void update_whenIdIsUnknown_throwsResourceNotFoundException() {
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.update(99L, request("NEW-001", 1L)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_whenIdIsUnknown_throwsResourceNotFoundException() {
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.delete(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_whenProductHasStockMovements_throwsBusinessRuleException() {
        Product product = new Product("FIL-PLA-BLK", "PLA noir", "bobine", 5, 1, BigDecimal.ONE, VatRate.STANDARD, SUPPLIER.getLeadTimeDays(), SUPPLIER);
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(stockMovementRepository.existsByProductId(1L)).thenReturn(true);

        assertThatThrownBy(() -> productService.delete(1L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Ce produit a des mouvements de stock : il ne peut pas être supprimé");
        verify(productRepository, never()).delete(any());
    }

    @Test
    void delete_whenProductIsInPurchaseOrder_throwsBusinessRuleException() {
        Product product = new Product("ELE-ESP32", "ESP32", "pièce", 5, 1, BigDecimal.ONE, VatRate.STANDARD, SUPPLIER.getLeadTimeDays(), SUPPLIER);
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(stockMovementRepository.existsByProductId(1L)).thenReturn(false);
        when(purchaseOrderLineRepository.existsByProductId(1L)).thenReturn(true);

        assertThatThrownBy(() -> productService.delete(1L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Ce produit figure dans des bons de commande : il ne peut pas être supprimé");
        verify(productRepository, never()).delete(any());
    }

    private static ProductRequest request(String sku, Long supplierId) {
        return new ProductRequest(sku, "Produit test", "pièce", 5, 10, new BigDecimal("1.50"), 21, 7, supplierId);
    }
}
