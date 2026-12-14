package be.makerhub.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.notification.NotificationService;
import be.makerhub.product.Product;
import be.makerhub.product.ProductRepository;
import be.makerhub.product.ProductService;
import be.makerhub.product.VatRate;
import be.makerhub.stock.dto.StockMovementRequest;
import be.makerhub.stock.dto.StockMovementResponse;
import be.makerhub.supplier.Supplier;
import be.makerhub.user.Role;
import be.makerhub.user.User;
import be.makerhub.user.UserService;

/**
 * Tests unitaires des règles métier de StockMovementService (repositories et ProductService simulés).
 * La requête atomique elle-même est testée sur une vraie base dans StockMovementIntegrationTest.
 */
@ExtendWith(MockitoExtension.class)
class StockMovementServiceTest {

    private static final Supplier SUPPLIER = new Supplier("Filaments Benelux", null, null, 4);
    private static final User AUTHOR = new User("magasinier", "hash", "Marc Magasinier", Role.MAGASINIER);

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ProductService productService;

    @Mock
    private UserService userService;

    @Mock
    private NotificationService notificationService;

    // refresh() simulé ne fait rien : le stock « relu » est celui du produit renvoyé par getProduct
    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private StockMovementService stockMovementService;

    @Test
    void create_entry_addsQuantityAndRecordsRealStockAfter() {
        when(productRepository.addToStock(1L, 5)).thenReturn(1);
        // Stock relu après la mise à jour : 12 + 5
        Product product = productWithStock(17);
        when(productService.getProduct(1L)).thenReturn(product);
        when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);
        when(stockMovementRepository.save(any(StockMovement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StockMovementResponse response = stockMovementService.create(
                new StockMovementRequest(1L, MovementType.IN, 5, "Réception"), "magasinier");

        // Seul le produit concerné est relu en base (la session n'est pas vidée)
        verify(entityManager).refresh(product);
        assertThat(response.type()).isEqualTo(MovementType.IN);
        assertThat(response.quantity()).isEqualTo(5);
        assertThat(response.stockAfter()).isEqualTo(17);
        assertThat(response.productSku()).isEqualTo("FIL-PLA-BLK");
        assertThat(response.createdByName()).isEqualTo("Marc Magasinier");
        assertThat(response.createdAt()).isNotNull();
    }

    /** Point d'entrée à paramètres métier, utilisé par la réception des bons de commande (et plus tard l'IA). */
    @Test
    void recordMovement_withBusinessParameters_recordsReasonAndAuthor() {
        when(productRepository.addToStock(1L, 4)).thenReturn(1);
        when(productService.getProduct(1L)).thenReturn(productWithStock(16));
        when(userService.getByUsername("responsable")).thenReturn(AUTHOR);
        when(stockMovementRepository.save(any(StockMovement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StockMovementResponse response = stockMovementService.recordMovement(
                1L, MovementType.IN, 4, "Réception du bon BC-2026-0007", "responsable");

        assertThat(response.quantity()).isEqualTo(4);
        assertThat(response.stockAfter()).isEqualTo(16);
        assertThat(response.reason()).isEqualTo("Réception du bon BC-2026-0007");
    }

    @Test
    void create_exit_subtractsQuantity() {
        // Une sortie se traduit par une variation négative du stock
        when(productRepository.addToStock(1L, -3)).thenReturn(1);
        when(productService.getProduct(1L)).thenReturn(productWithStock(9));
        when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);
        when(stockMovementRepository.save(any(StockMovement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StockMovementResponse response = stockMovementService.create(
                new StockMovementRequest(1L, MovementType.OUT, 3, null), "magasinier");

        assertThat(response.type()).isEqualTo(MovementType.OUT);
        assertThat(response.stockAfter()).isEqualTo(9);
    }

    /**
     * Le service des notifications reçoit le produit relu (stock après) et le stock AVANT le mouvement,
     * déduit de la variation : c'est lui qui décide si le seuil vient d'être franchi.
     */
    @Test
    void recordMovement_passesExactStockBeforeToThresholdCheck() {
        when(productRepository.addToStock(1L, -7)).thenReturn(1);
        Product product = productWithStock(5);
        when(productService.getProduct(1L)).thenReturn(product);
        when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);
        when(stockMovementRepository.save(any(StockMovement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        stockMovementService.recordMovement(1L, MovementType.OUT, 7, null, "magasinier");

        // Stock relu 5 après une sortie de 7 : il y en avait 12 avant
        verify(notificationService).notifyIfThresholdReached(product, 12);
    }

    @Test
    void recordMovement_refusedForInsufficientStock_createsNoNotification() {
        when(productRepository.addToStock(1L, -5)).thenReturn(0);
        when(productService.getProduct(1L)).thenReturn(productWithStock(2));

        assertThatThrownBy(() -> stockMovementService.recordMovement(1L, MovementType.OUT, 5, null, "magasinier"))
                .isInstanceOf(BusinessRuleException.class);
        verify(notificationService, never()).notifyIfThresholdReached(any(), anyInt());
    }

    @Test
    void create_exitAboveStock_throwsBusinessRuleExceptionWithAvailableStock() {
        // La requête atomique ne modifie aucune ligne : le stock (2) ne suffit pas pour sortir 5
        when(productRepository.addToStock(1L, -5)).thenReturn(0);
        when(productService.getProduct(1L)).thenReturn(productWithStock(2));

        assertThatThrownBy(() -> stockMovementService.create(
                new StockMovementRequest(1L, MovementType.OUT, 5, null), "magasinier"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Stock insuffisant : 2 disponible(s)");
        verify(stockMovementRepository, never()).save(any());
    }

    @Test
    void create_withUnknownProduct_throwsResourceNotFoundException() {
        when(productRepository.addToStock(99L, 5)).thenReturn(0);
        when(productService.getProduct(99L)).thenThrow(new ResourceNotFoundException("Produit introuvable (id 99)"));

        assertThatThrownBy(() -> stockMovementService.create(
                new StockMovementRequest(99L, MovementType.IN, 5, null), "magasinier"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(stockMovementRepository, never()).save(any());
    }

    @Test
    void create_withUnknownAuthor_throwsResourceNotFoundException() {
        // Le stock a déjà été modifié en base : l'exception annule la transaction, donc ce changement aussi
        when(productRepository.addToStock(1L, 5)).thenReturn(1);
        when(productService.getProduct(1L)).thenReturn(productWithStock(17));
        when(userService.getByUsername("fantome"))
                .thenThrow(new ResourceNotFoundException("Utilisateur introuvable : fantome"));

        assertThatThrownBy(() -> stockMovementService.create(
                new StockMovementRequest(1L, MovementType.IN, 5, null), "fantome"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Utilisateur introuvable : fantome");
        verify(stockMovementRepository, never()).save(any());
    }

    @Test
    void create_withBlankReason_storesNullReason() {
        when(productRepository.addToStock(1L, 1)).thenReturn(1);
        when(productService.getProduct(1L)).thenReturn(productWithStock(13));
        when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);
        when(stockMovementRepository.save(any(StockMovement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StockMovementResponse response = stockMovementService.create(
                new StockMovementRequest(1L, MovementType.IN, 1, "   "), "magasinier");

        assertThat(response.reason()).isNull();
    }

    @Test
    void create_withReasonSurroundedBySpaces_storesStrippedReason() {
        when(productRepository.addToStock(1L, 1)).thenReturn(1);
        when(productService.getProduct(1L)).thenReturn(productWithStock(13));
        when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);
        when(stockMovementRepository.save(any(StockMovement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StockMovementResponse response = stockMovementService.create(
                new StockMovementRequest(1L, MovementType.IN, 1, "  Inventaire  "), "magasinier");

        assertThat(response.reason()).isEqualTo("Inventaire");
    }

    @Test
    void totalsBetween_returnsTheAggregatedTotalsOfThePeriod() {
        Instant from = Instant.parse("2026-11-23T00:00:00Z");
        Instant to = Instant.parse("2026-11-30T00:00:00Z");
        ProductMovementTotals totals = new ProductMovementTotals(1L, "FIL-PLA-BLK", "PLA noir", "bobine", 10, 4, 2, 1);
        when(stockMovementRepository.sumTotalsByProductBetween(from, to)).thenReturn(List.of(totals));

        assertThat(stockMovementService.totalsBetween(from, to)).containsExactly(totals);
    }

    /**
     * Product n'a volontairement pas de setter pour le stock (il ne change que par un mouvement) :
     * le test simule donc la valeur relue en base en écrivant directement le champ.
     */
    private static Product productWithStock(int stock) {
        Product product = new Product("FIL-PLA-BLK", "PLA noir", "bobine", 5, 1, BigDecimal.ONE, VatRate.STANDARD, SUPPLIER.getLeadTimeDays(), SUPPLIER);
        ReflectionTestUtils.setField(product, "currentStock", stock);
        return product;
    }
}
