package be.makerhub.order;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.Product;
import be.makerhub.product.ProductService;
import be.makerhub.supplier.Supplier;
import be.makerhub.supplier.SupplierService;
import be.makerhub.user.User;
import be.makerhub.user.UserService;

/**
 * Consultation et gestion manuelle des bons de commande : création d'un brouillon, lignes,
 * validation, annulation, suppression.
 *
 * Les règles (statut requis, produit du bon fournisseur, pas de doublon…) sont vérifiées par l'entité
 * PurchaseOrder elle-même ; ce service charge les données, appelle l'entité et renvoie le DTO.
 * Ses méthodes publiques sont prévues pour être réutilisées (propositions automatiques, réception,
 * tableau de bord, assistant IA).
 */
@Service
@Transactional(readOnly = true)
public class PurchaseOrderService {

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final SupplierService supplierService;
    private final ProductService productService;
    private final UserService userService;
    private final Clock clock;

    public PurchaseOrderService(PurchaseOrderRepository purchaseOrderRepository, SupplierService supplierService,
                                ProductService productService, UserService userService, Clock clock) {
        this.purchaseOrderRepository = purchaseOrderRepository;
        this.supplierService = supplierService;
        this.productService = productService;
        this.userService = userService;
        this.clock = clock;
    }

    /** Bons du plus récent au plus ancien ; status est un filtre facultatif (null = tous). */
    public List<PurchaseOrderSummary> findAll(PurchaseOrderStatus status) {
        LocalDate today = today();
        return purchaseOrderRepository.search(status).stream()
                .map(order -> PurchaseOrderMapper.toSummary(order, today))
                .toList();
    }

    /**
     * Bons dont la livraison est attendue (validés ou partiellement reçus), de la livraison prévue la plus
     * ancienne à la plus lointaine : les retards éventuels sont donc en tête. Le champ late de chaque résumé
     * dit si le bon est en retard. Utilisé par le tableau de bord et la vérification des retards.
     */
    public List<PurchaseOrderSummary> findAwaitingDelivery() {
        LocalDate today = today();
        return purchaseOrderRepository.findByStatusesByExpectedDelivery(PurchaseOrderStatus.AWAITING_DELIVERY).stream()
                .map(order -> PurchaseOrderMapper.toSummary(order, today))
                .toList();
    }

    /** Nombre de bons en brouillon (compteur du tableau de bord), sans les charger. */
    public long countDrafts() {
        return purchaseOrderRepository.countByStatus(PurchaseOrderStatus.DRAFT);
    }

    public PurchaseOrderDetail findById(Long id) {
        return toDetail(getOrder(id));
    }

    /** Crée à la main un brouillon vide pour un fournisseur ; l'utilisateur connecté en est l'auteur. */
    @Transactional
    public PurchaseOrderDetail create(Long supplierId, String username) {
        return toDetail(createDraft(supplierService.getSupplier(supplierId), userService.getByUsername(username)));
    }

    /**
     * Ajoute un produit au brouillon, au prix actuel du catalogue, sans justification (saisie manuelle).
     * Refusé (409) si le bon n'est plus un brouillon, si le produit vient d'un autre fournisseur
     * ou s'il figure déjà dans le bon.
     */
    @Transactional
    public PurchaseOrderDetail addLine(Long orderId, Long productId, int quantity) {
        PurchaseOrder order = getOrderForUpdate(orderId);
        Product product = productService.getProduct(productId);
        order.addLine(product, quantity, null);
        // Envoie la nouvelle ligne en base tout de suite : c'est l'INSERT qui lui attribue son id,
        // indispensable dans la réponse pour que le frontend puisse ensuite la modifier ou la supprimer
        purchaseOrderRepository.flush();
        return toDetail(order);
    }

    /** Nouvelle quantité d'une ligne de brouillon ; une justification automatique est conservée. */
    @Transactional
    public PurchaseOrderDetail updateLine(Long orderId, Long lineId, int quantity) {
        PurchaseOrder order = getOrderForUpdate(orderId);
        order.changeLineQuantity(lineId, quantity);
        return toDetail(order);
    }

    @Transactional
    public PurchaseOrderDetail removeLine(Long orderId, Long lineId) {
        PurchaseOrder order = getOrderForUpdate(orderId);
        order.removeLine(lineId);
        return toDetail(order);
    }

    /**
     * Valide un brouillon (au moins une ligne) : il devient le document envoyé au fournisseur.
     * La livraison est attendue après le délai du fournisseur, compté à partir d'aujourd'hui.
     */
    @Transactional
    public PurchaseOrderDetail validate(Long id) {
        PurchaseOrder order = getOrderForUpdate(id);
        LocalDate expectedDeliveryDate = today().plusDays(order.getSupplier().getLeadTimeDays());
        order.validate(clock.instant(), expectedDeliveryDate);
        return toDetail(order);
    }

    /** Annule un bon validé dont rien n'a encore été reçu. */
    @Transactional
    public PurchaseOrderDetail cancel(Long id) {
        PurchaseOrder order = getOrderForUpdate(id);
        order.cancel();
        return toDetail(order);
    }

    /** Supprime un brouillon et ses lignes ; un bon validé reste dans l'historique (il s'annule). */
    @Transactional
    public void delete(Long id) {
        PurchaseOrder order = getOrderForUpdate(id);
        order.requireDraft();
        purchaseOrderRepository.delete(order);
    }

    /**
     * Crée et enregistre un brouillon vide, numéroté BC-AAAA-NNNN (année en cours, numéro de la séquence).
     * Utilisé par la création manuelle et par les propositions automatiques (et plus tard par l'assistant IA).
     * L'auteur est reçu déjà chargé : une génération qui crée plusieurs brouillons ne le relit qu'une fois.
     */
    @Transactional
    public PurchaseOrder createDraft(Supplier supplier, User author) {
        String reference = "BC-%d-%04d".formatted(today().getYear(), purchaseOrderRepository.nextReferenceNumber());
        return purchaseOrderRepository.save(new PurchaseOrder(reference, supplier, author, clock.instant()));
    }

    /** Bon avec tout son détail (fournisseur, auteur, lignes, produits) ; 404 s'il n'existe pas. */
    public PurchaseOrder getOrder(Long id) {
        return purchaseOrderRepository.findDetailById(id).orElseThrow(() -> orderNotFound(id));
    }

    /**
     * Bon à MODIFIER : sa ligne est d'abord verrouillée jusqu'à la fin de la transaction, puis son détail
     * est chargé. Toutes les écritures passent par ici AVANT de vérifier le statut : deux modifications
     * simultanées du même bon (ex. validation et changement de quantité) s'exécutent ainsi l'une après
     * l'autre, et la seconde voit le statut laissé par la première.
     * Utilisée aussi par ReceptionService (réception et solde), qui modifie le bon dans sa propre transaction.
     */
    @Transactional
    public PurchaseOrder getOrderForUpdate(Long id) {
        purchaseOrderRepository.findByIdForUpdate(id).orElseThrow(() -> orderNotFound(id));
        // Même transaction : Hibernate complète le bon déjà verrouillé avec ses lignes et leurs produits
        return getOrder(id);
    }

    /** « Aujourd'hui » dans le fuseau de l'atelier (voir ClockConfig). */
    LocalDate today() {
        return LocalDate.now(clock);
    }

    private PurchaseOrderDetail toDetail(PurchaseOrder order) {
        return PurchaseOrderMapper.toDetail(order, today());
    }

    private static ResourceNotFoundException orderNotFound(Long id) {
        return new ResourceNotFoundException("Bon de commande introuvable (id " + id + ")");
    }
}
