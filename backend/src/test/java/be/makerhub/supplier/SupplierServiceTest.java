package be.makerhub.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.order.PurchaseOrderRepository;
import be.makerhub.product.ProductRepository;
import be.makerhub.supplier.dto.SupplierRequest;
import be.makerhub.supplier.dto.SupplierResponse;

/**
 * Tests unitaires des règles métier de SupplierService (repositories simulés, ni base ni Spring).
 */
@ExtendWith(MockitoExtension.class)
class SupplierServiceTest {

    @Mock
    private SupplierRepository supplierRepository;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private PurchaseOrderRepository purchaseOrderRepository;

    @InjectMocks
    private SupplierService supplierService;

    @Test
    void create_whenNameAlreadyExistsWithSurroundingSpaces_throwsBusinessRuleException() {
        // Les espaces sont retirés avant la vérification : le doublon est bien détecté
        when(supplierRepository.existsByNameIgnoreCase("Visserie Express")).thenReturn(true);
        var request = new SupplierRequest("  Visserie Express ", null, null, 2);

        assertThatThrownBy(() -> supplierService.create(request))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Un fournisseur porte déjà ce nom");
        verify(supplierRepository, never()).save(any());
    }

    @Test
    void create_withEmptyEmailAndPhone_storesNull() {
        when(supplierRepository.existsByNameIgnoreCase("Nouveau")).thenReturn(false);
        when(supplierRepository.save(any(Supplier.class))).thenAnswer(invocation -> invocation.getArgument(0));

        supplierService.create(new SupplierRequest("Nouveau", "", "  ", 5));

        ArgumentCaptor<Supplier> saved = ArgumentCaptor.forClass(Supplier.class);
        verify(supplierRepository).save(saved.capture());
        assertThat(saved.getValue().getEmail()).isNull();
        assertThat(saved.getValue().getPhone()).isNull();
        assertThat(saved.getValue().getLeadTimeDays()).isEqualTo(5);
    }

    @Test
    void create_stripsSurroundingSpacesBeforeSaving() {
        when(supplierRepository.existsByNameIgnoreCase("Nouveau")).thenReturn(false);
        when(supplierRepository.save(any(Supplier.class))).thenAnswer(invocation -> invocation.getArgument(0));

        supplierService.create(new SupplierRequest(" Nouveau ", " info@nouveau.be ", " 0470 12 34 56 ", 5));

        ArgumentCaptor<Supplier> saved = ArgumentCaptor.forClass(Supplier.class);
        verify(supplierRepository).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("Nouveau");
        assertThat(saved.getValue().getEmail()).isEqualTo("info@nouveau.be");
        assertThat(saved.getValue().getPhone()).isEqualTo("0470 12 34 56");
    }

    @Test
    void update_whenNameBelongsToAnotherSupplier_throwsBusinessRuleException() {
        Supplier supplier = new Supplier("Ancien nom", null, null, 3);
        when(supplierRepository.findById(1L)).thenReturn(Optional.of(supplier));
        when(supplierRepository.existsByNameIgnoreCaseAndIdNot("Visserie Express", 1L)).thenReturn(true);
        var request = new SupplierRequest("Visserie Express", null, null, 3);

        assertThatThrownBy(() -> supplierService.update(1L, request))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(supplier.getName()).isEqualTo("Ancien nom");
    }

    @Test
    void update_whenIdIsUnknown_throwsResourceNotFoundException() {
        when(supplierRepository.findById(99L)).thenReturn(Optional.empty());
        var request = new SupplierRequest("Nom", null, null, 3);

        assertThatThrownBy(() -> supplierService.update(99L, request))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_whenSupplierStillHasProducts_throwsBusinessRuleException() {
        Supplier supplier = new Supplier("Filaments Benelux", null, null, 4);
        when(supplierRepository.findById(1L)).thenReturn(Optional.of(supplier));
        when(productRepository.existsBySupplierId(1L)).thenReturn(true);

        assertThatThrownBy(() -> supplierService.delete(1L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Ce fournisseur est encore lié à des produits");
        verify(supplierRepository, never()).delete(any());
    }

    @Test
    void delete_whenSupplierHasPurchaseOrders_throwsBusinessRuleException() {
        Supplier supplier = new Supplier("Sans produit mais commandé", null, null, 4);
        when(supplierRepository.findById(1L)).thenReturn(Optional.of(supplier));
        when(productRepository.existsBySupplierId(1L)).thenReturn(false);
        when(purchaseOrderRepository.existsBySupplierId(1L)).thenReturn(true);

        assertThatThrownBy(() -> supplierService.delete(1L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Ce fournisseur a des bons de commande : il ne peut pas être supprimé");
        verify(supplierRepository, never()).delete(any());
    }

    @Test
    void delete_whenSupplierHasNoProduct_deletesIt() {
        Supplier supplier = new Supplier("Sans produit", null, null, 4);
        when(supplierRepository.findById(1L)).thenReturn(Optional.of(supplier));
        when(productRepository.existsBySupplierId(1L)).thenReturn(false);

        supplierService.delete(1L);

        verify(supplierRepository).delete(supplier);
    }

    @Test
    void search_withText_searchesNameContainingTheStrippedText() {
        when(supplierRepository.findByNameContainingIgnoreCaseOrderByNameAsc("visserie"))
                .thenReturn(List.of(new Supplier("Visserie Express", null, null, 2)));

        List<SupplierResponse> suppliers = supplierService.search("  visserie ");

        assertThat(suppliers).extracting(SupplierResponse::name).containsExactly("Visserie Express");
    }

    @Test
    void search_withBlankText_returnsAllSuppliers() {
        when(supplierRepository.findAllByOrderByNameAsc()).thenReturn(List.of(
                new Supplier("Atelier Fournitures", null, null, 6), new Supplier("Visserie Express", null, null, 2)));

        assertThat(supplierService.search("  ")).hasSize(2);
        verify(supplierRepository, never()).findByNameContainingIgnoreCaseOrderByNameAsc(any());
    }

    @Test
    void delete_whenIdIsUnknown_throwsResourceNotFoundException() {
        when(supplierRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> supplierService.delete(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
