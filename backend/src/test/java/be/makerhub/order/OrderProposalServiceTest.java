package be.makerhub.order;

import static be.makerhub.order.OrderTestData.AUTHOR;
import static be.makerhub.order.OrderTestData.NOW;
import static be.makerhub.order.OrderTestData.addLine;
import static be.makerhub.order.OrderTestData.draft;
import static be.makerhub.order.OrderTestData.product;
import static be.makerhub.order.OrderTestData.supplier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.forecast.Forecast;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.order.dto.ProposalResponse;
import be.makerhub.product.Product;
import be.makerhub.settings.AppSettingsService;
import be.makerhub.settings.SettingsTestData;
import be.makerhub.supplier.Supplier;
import be.makerhub.supplier.SupplierService;
import be.makerhub.user.UserService;

/**
 * Tests unitaires de la génération des propositions : choix des produits, regroupement par fournisseur,
 * réutilisation du brouillon existant, produits déjà en brouillon ignorés, quantités déjà en commande.
 * Les prévisions et les repositories sont simulés.
 */
@ExtendWith(MockitoExtension.class)
class OrderProposalServiceTest {

    // Délai de 10 jours
    private final Supplier electro = supplier(1L, "ElectroComposants", 10);
    // Délai de 2 jours
    private final Supplier screws = supplier(2L, "Visserie Express", 2);

    // Stock 4, seuil 10, conditionnement 5
    private final Product esp32 = product(10L, "ESP32", electro, 4, 10, 5, "7.90");
    private final Product nema = product(11L, "NEMA 17", electro, 1, 4, 2, "14.50");
    private final Product screw = product(20L, "Vis M4", screws, 150, 200, 100, "0.11");

    @Mock
    private ForecastService forecastService;

    @Mock
    private PurchaseOrderRepository purchaseOrderRepository;

    @Mock
    private PurchaseOrderLineRepository purchaseOrderLineRepository;

    @Mock
    private PurchaseOrderService purchaseOrderService;

    @Mock
    private SupplierService supplierService;

    @Mock
    private UserService userService;

    @Mock
    private AppSettingsService appSettingsService;

    private OrderProposalService orderProposalService;

    @BeforeEach
    void setUp() {
        orderProposalService = new OrderProposalService(forecastService, purchaseOrderRepository,
                purchaseOrderLineRepository, purchaseOrderService, supplierService, userService,
                appSettingsService, Clock.fixed(NOW, ZoneOffset.UTC));
        // Couverture d'origine (14 jours) ; lenient : un fournisseur introuvable arrête la génération avant
        lenient().when(appSettingsService.current()).thenReturn(SettingsTestData.DEFAULT_SETTINGS);
        // Toute génération charge l'auteur des brouillons qu'elle pourrait créer ; lenient : l'aperçu,
        // en lecture seule, ne le charge jamais
        lenient().when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);
    }

    @Test
    void generate_withoutDraft_createsOneDraftPerSupplierWithJustifiedLines() {
        givenForecasts(
                forecast(esp32, 14.0 / 30, ForecastStatus.CRITICAL),
                forecast(nema, 0, ForecastStatus.TO_ORDER),
                forecast(screw, 1.0, ForecastStatus.TO_ORDER));
        givenOnOrder(new QuantityOnOrder(10L, 10));
        givenDrafts();
        PurchaseOrder newElectroDraft = draft(100L, electro);
        PurchaseOrder newScrewDraft = draft(101L, screws);
        when(purchaseOrderService.createDraft(electro, AUTHOR)).thenReturn(newElectroDraft);
        when(purchaseOrderService.createDraft(screws, AUTHOR)).thenReturn(newScrewDraft);

        ProposalResponse response = orderProposalService.generateProposals("magasinier");

        assertThat(response.createdLineCount()).isEqualTo(3);
        // Deux brouillons créés, mais l'auteur n'est lu qu'une fois
        verify(userService, times(1)).getByUsername("magasinier");
        assertThat(response.orders()).extracting(summary -> summary.id()).containsExactly(100L, 101L);
        // ESP32 : 11,2 + 10 − 4 − 10 déjà en commande = 7,2 → 10 ; NEMA : 0 + 4 − 1 = 3 → 4
        assertThat(newElectroDraft.getLines()).extracting(PurchaseOrderLine::getQuantityOrdered).containsExactly(10, 4);
        assertThat(newElectroDraft.getLines().getFirst().getJustification())
                .contains("− déjà en commande 10 ; besoin 7,2 → 10 (conditionnement de 5).");
        // Vis : 1 × 16 + 200 − 150 = 66 → 100
        assertThat(newScrewDraft.getLines()).singleElement()
                .satisfies(line -> assertThat(line.getQuantityOrdered()).isEqualTo(100));
    }

    @Test
    void generate_reusesMostRecentDraftOfTheSupplier() {
        givenForecasts(forecast(esp32, 14.0 / 30, ForecastStatus.CRITICAL));
        givenOnOrder();
        PurchaseOrder recentDraft = draft(7L, electro);
        PurchaseOrder olderDraft = draft(3L, electro);
        // Le repository renvoie les brouillons du plus récent au plus ancien
        givenDrafts(recentDraft, olderDraft);

        ProposalResponse response = orderProposalService.generateProposals("magasinier");

        assertThat(response.orders()).singleElement().satisfies(summary -> assertThat(summary.id()).isEqualTo(7L));
        assertThat(recentDraft.getLines()).hasSize(1);
        assertThat(olderDraft.getLines()).isEmpty();
        verify(purchaseOrderService, never()).createDraft(any(), any());
    }

    @Test
    void generate_ignoresProductAlreadyInADraft() {
        givenForecasts(forecast(esp32, 14.0 / 30, ForecastStatus.CRITICAL));
        givenOnOrder();
        PurchaseOrder existingDraft = draft(7L, electro);
        addLine(existingDraft, 1L, esp32, 3, null);
        givenDrafts(existingDraft);

        ProposalResponse response = orderProposalService.generateProposals("magasinier");

        assertThat(response.orders()).isEmpty();
        assertThat(response.createdLineCount()).isZero();
        // La ligne saisie par le magasinier reste telle quelle
        assertThat(existingDraft.getLines()).singleElement()
                .satisfies(line -> assertThat(line.getQuantityOrdered()).isEqualTo(3));
    }

    @Test
    void generate_ignoresOkProductsAndProductsAlreadyCoveredByOrders() {
        givenForecasts(
                forecast(nema, 0, ForecastStatus.OK),
                // Besoin 66 couvert par les 200 vis déjà en commande
                forecast(screw, 1.0, ForecastStatus.TO_ORDER));
        givenOnOrder(new QuantityOnOrder(20L, 200));
        givenDrafts();

        ProposalResponse response = orderProposalService.generateProposals("magasinier");

        assertThat(response.orders()).isEmpty();
        assertThat(response.createdLineCount()).isZero();
        verify(purchaseOrderService, never()).createDraft(any(), any());
    }

    @Test
    void generate_countsOnlyOrdersAwaitingDeliveryAsAlreadyOrdered() {
        givenForecasts();
        givenOnOrder();
        givenDrafts();

        orderProposalService.generateProposals("magasinier");

        // Le verrou de génération est pris AVANT toute lecture, puis les bons en préparation sont verrouillés
        // (SELECT … FOR UPDATE) avant les commandes en cours : leur statut ne peut plus changer pendant la génération
        InOrder calls = inOrder(purchaseOrderRepository, purchaseOrderLineRepository);
        calls.verify(purchaseOrderRepository).acquireTransactionLock(OrderProposalService.PROPOSAL_LOCK_KEY);
        calls.verify(purchaseOrderRepository).lockByStatuses(PurchaseOrderStatus.IN_PREPARATION);
        calls.verify(purchaseOrderLineRepository).sumQuantityOnOrderByProduct(PurchaseOrderStatus.AWAITING_DELIVERY);
        // La génération ne lit jamais les bons en préparation sans verrou
        verify(purchaseOrderRepository, never()).findByStatusesNewestFirst(any());
        assertThat(PurchaseOrderStatus.AWAITING_DELIVERY)
                .containsExactlyInAnyOrder(PurchaseOrderStatus.VALIDATED, PurchaseOrderStatus.PARTIALLY_RECEIVED);
    }

    @Test
    void generateForSupplier_proposesOnlyProductsOfThatSupplierUnderTheSameLock() {
        givenForecasts(
                forecast(esp32, 14.0 / 30, ForecastStatus.CRITICAL),
                forecast(screw, 1.0, ForecastStatus.TO_ORDER));
        givenOnOrder();
        givenDrafts();
        PurchaseOrder newScrewDraft = draft(101L, screws);
        when(purchaseOrderService.createDraft(screws, AUTHOR)).thenReturn(newScrewDraft);

        ProposalResponse response = orderProposalService.generateProposalsForSupplier(2L, "magasinier");

        assertThat(response.createdLineCount()).isEqualTo(1);
        assertThat(response.orders()).singleElement().satisfies(summary -> assertThat(summary.id()).isEqualTo(101L));
        assertThat(newScrewDraft.getLines()).singleElement()
                .satisfies(line -> assertThat(line.getProduct()).isSameAs(screw));
        verify(purchaseOrderService, never()).createDraft(electro, AUTHOR);
        verify(purchaseOrderRepository).acquireTransactionLock(OrderProposalService.PROPOSAL_LOCK_KEY);
    }

    @Test
    void generateForSupplier_unknownSupplier_throwsNotFoundBeforeAnyWrite() {
        when(supplierService.getSupplier(99L)).thenThrow(new ResourceNotFoundException("Fournisseur introuvable (id 99)"));

        assertThatThrownBy(() -> orderProposalService.generateProposalsForSupplier(99L, "magasinier"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(purchaseOrderRepository, never()).acquireTransactionLock(OrderProposalService.PROPOSAL_LOCK_KEY);
        verify(purchaseOrderService, never()).createDraft(any(), any());
    }

    @Test
    void preview_computesSameQuantitiesAsGenerationWithoutWritingAnything() {
        givenForecasts(
                forecast(esp32, 14.0 / 30, ForecastStatus.CRITICAL),
                forecast(nema, 0, ForecastStatus.OK),
                // Besoin 66 couvert par les 200 vis déjà en commande
                forecast(screw, 1.0, ForecastStatus.TO_ORDER));
        givenOnOrder(new QuantityOnOrder(10L, 10), new QuantityOnOrder(20L, 200));
        PurchaseOrder existingDraft = draft(7L, screws);
        addLine(existingDraft, 1L, screw, 100, null);
        givenDrafts(existingDraft);

        List<ProposalPreview> previews = orderProposalService.previewProposals();

        // Le produit OK n'est pas proposé ; l'ordre est celui des prévisions
        assertThat(previews).extracting(ProposalPreview::productId).containsExactly(10L, 20L);
        assertThat(previews.getFirst()).satisfies(preview -> {
            // ESP32 : 11,2 + 10 − 4 − 10 déjà en commande = 7,2 → 10, comme la génération
            assertThat(preview.proposedQuantity()).isEqualTo(10);
            assertThat(preview.quantityOnOrder()).isEqualTo(10);
            assertThat(preview.supplierId()).isEqualTo(1L);
            assertThat(preview.justification()).contains("besoin 7,2 → 10 (conditionnement de 5).");
            assertThat(preview.alreadyInDraft()).isFalse();
        });
        assertThat(previews.get(1)).satisfies(preview -> {
            assertThat(preview.proposedQuantity()).isZero();
            assertThat(preview.alreadyInDraft()).isTrue();
        });
        // Lecture seule : ni verrou, ni auteur, ni brouillon créé ou complété
        verify(purchaseOrderRepository, never()).acquireTransactionLock(OrderProposalService.PROPOSAL_LOCK_KEY);
        verify(userService, never()).getByUsername(any());
        verify(purchaseOrderService, never()).createDraft(any(), any());
        assertThat(existingDraft.getLines()).hasSize(1);
    }

    /**
     * Délai propre au produit (3 jours) différent du délai habituel de son fournisseur (10 jours) : la quantité
     * et sa justification utilisent le délai du produit.
     */
    @Test
    void preview_usesTheProductLeadTimeRatherThanTheSupplierOne() {
        // Stock 0, seuil 0, conditionnement 1
        Product fastProduct = product(12L, "Résistance 220 Ω", electro, 0, 0, 1, "0.05", 3);
        givenForecasts(forecast(fastProduct, 1.0, ForecastStatus.OUT_OF_STOCK));
        givenOnOrder();
        givenDrafts();

        List<ProposalPreview> previews = orderProposalService.previewProposals();

        // 1 × (3 + 14) = 17 ; avec le délai du fournisseur, ce serait 1 × (10 + 14) = 24
        assertThat(previews).singleElement().satisfies(preview -> {
            assertThat(preview.proposedQuantity()).isEqualTo(17);
            assertThat(preview.justification()).contains("× (délai 3 j + couverture 14 j)", "→ 17 ");
        });
    }

    private void givenForecasts(ProductForecast... forecasts) {
        when(forecastService.calculateAll()).thenReturn(List.of(forecasts));
    }

    private void givenOnOrder(QuantityOnOrder... quantities) {
        when(purchaseOrderLineRepository.sumQuantityOnOrderByProduct(PurchaseOrderStatus.AWAITING_DELIVERY))
                .thenReturn(List.of(quantities));
    }

    /**
     * Bons en préparation existants, du plus récent au plus ancien. La génération les lit verrouillés (puis avec
     * leurs lignes), l'aperçu sans verrou : lenient, chaque test n'emprunte qu'un des deux chemins.
     */
    private void givenDrafts(PurchaseOrder... drafts) {
        List<PurchaseOrder> orders = List.of(drafts);
        lenient().when(purchaseOrderRepository.lockByStatuses(PurchaseOrderStatus.IN_PREPARATION)).thenReturn(orders);
        lenient().when(purchaseOrderRepository.findByIdsNewestFirst(orders.stream().map(PurchaseOrder::getId).toList()))
                .thenReturn(orders);
        lenient().when(purchaseOrderRepository.findByStatusesNewestFirst(PurchaseOrderStatus.IN_PREPARATION))
                .thenReturn(orders);
    }

    private static ProductForecast forecast(Product product, double averageDailyConsumption, ForecastStatus status) {
        return new ProductForecast(product,
                new Forecast(averageDailyConsumption, averageDailyConsumption, null, null, status, false));
    }
}
