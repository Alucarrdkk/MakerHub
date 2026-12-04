package be.makerhub.order;

import static be.makerhub.common.TextNormalizer.blankToNull;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.PageResponse;
import be.makerhub.common.Pagination;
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
 * annulation, suppression. Le circuit validation / approbation est dans PurchaseOrderApprovalService.
 *
 * Les règles (statut requis, produit du bon fournisseur, pas de doublon…) sont vérifiées par l'entité
 * PurchaseOrder elle-même ; ce service charge les données, appelle l'entité et renvoie le DTO.
 * Ses méthodes publiques sont prévues pour être réutilisées (propositions automatiques, réception,
 * approbation, tableau de bord, assistant IA).
 *
 * C'est aussi le SEUL endroit qui lit le seuil d'approbation dans la configuration
 * (app.orders.approval-threshold) : les autres classes le reçoivent par approvalThreshold().
 */
@Service
@Transactional(readOnly = true)
public class PurchaseOrderService {

    private final PurchaseOrderRepository purchaseOrderRepository;
    // Totaux des lignes de la liste paginée, calculés par la base sans charger les lignes
    private final PurchaseOrderLineRepository purchaseOrderLineRepository;
    private final SupplierService supplierService;
    private final ProductService productService;
    private final UserService userService;
    private final Clock clock;
    private final BigDecimal approvalThreshold;

    public PurchaseOrderService(PurchaseOrderRepository purchaseOrderRepository,
                                PurchaseOrderLineRepository purchaseOrderLineRepository,
                                SupplierService supplierService, ProductService productService,
                                UserService userService, Clock clock,
                                @Value("${app.orders.approval-threshold}") BigDecimal approvalThreshold) {
        this.purchaseOrderRepository = purchaseOrderRepository;
        this.purchaseOrderLineRepository = purchaseOrderLineRepository;
        this.supplierService = supplierService;
        this.productService = productService;
        this.userService = userService;
        this.clock = clock;
        this.approvalThreshold = checkedThreshold(approvalThreshold);
    }

    /**
     * Seuil contrôlé dès le démarrage : une valeur négative est une erreur de configuration, on refuse de
     * démarrer avec un message clair plutôt que de laisser passer des bons sans contrôle.
     * Ramené à 2 décimales (centimes) : « 500 » s'affiche et se compare comme « 500,00 € ».
     */
    private static BigDecimal checkedThreshold(BigDecimal threshold) {
        if (threshold == null || threshold.signum() < 0) {
            throw new IllegalStateException("Configuration invalide : app.orders.approval-threshold "
                    + "(variable ORDER_APPROVAL_THRESHOLD) doit être un montant positif ou nul, reçu : " + threshold);
        }
        return threshold.setScale(2, RoundingMode.HALF_UP);
    }

    /** Montant total (euros, hors taxes) au-delà duquel un bon doit être approuvé par un responsable. */
    public BigDecimal approvalThreshold() {
        return approvalThreshold;
    }

    /**
     * Une page de bons, du plus récent au plus ancien. Filtres facultatifs, combinables :
     * status (null = tous) et search, texte cherché sans tenir compte de la casse dans la référence
     * ou le nom du fournisseur (null ou blanc = pas de filtre).
     * Trois requêtes au plus, quelle que soit la taille de page : la page (avec les fournisseurs),
     * le comptage total, et les totaux des lignes des bons de la page.
     */
    public PageResponse<PurchaseOrderSummary> search(PurchaseOrderStatus status, String search, int page, int size) {
        Page<PurchaseOrder> orders = purchaseOrderRepository.search(
                status, containsPattern(search), Pagination.pageRequest(page, size));
        Map<Long, OrderLineTotals> totalsByOrder = lineTotalsOf(orders.getContent());
        LocalDate today = today();
        return PageResponse.from(orders.map(order -> PurchaseOrderMapper.toSummary(order, today,
                totalsByOrder.getOrDefault(order.getId(), OrderLineTotals.none(order.getId())))));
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

    /** Nombre de bons à approuver (compteur du tableau de bord), sans les charger. */
    public long countPendingApproval() {
        return purchaseOrderRepository.countByStatus(PurchaseOrderStatus.PENDING_APPROVAL);
    }

    /**
     * Les bons à approuver les plus récents (au plus limit), avec leur nombre total : utilisé par l'assistant IA.
     * Même lecture que la liste filtrée sur PENDING_APPROVAL, donc mêmes chiffres que la page Bons de commande.
     */
    public PageResponse<PurchaseOrderSummary> findPendingApproval(int limit) {
        return search(PurchaseOrderStatus.PENDING_APPROVAL, null, 0, limit);
    }

    public PurchaseOrderDetail findById(Long id) {
        return toDetail(getOrder(id));
    }

    /**
     * Bon désigné par sa référence (ex. « BC-2026-0042 », sans tenir compte de la casse ni des espaces autour) :
     * c'est ainsi que l'utilisateur cite un bon à l'assistant IA. 404 si aucun bon ne porte cette référence.
     */
    public PurchaseOrderDetail findByReference(String reference) {
        String cleanReference = reference == null ? "" : reference.strip();
        PurchaseOrder order = purchaseOrderRepository.findByReferenceIgnoreCase(cleanReference)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Bon de commande introuvable (référence " + cleanReference + ")"));
        // Relu avec tout son détail (lignes et produits) en une requête
        return findById(order.getId());
    }

    /**
     * Bons validés pendant la période [from, to[, du plus ancien au plus récent (bilan du rapport hebdomadaire).
     * Le statut actuel de chaque bon est dans le résumé : un bon validé puis annulé y figure aussi.
     */
    public List<PurchaseOrderSummary> findValidatedBetween(Instant from, Instant to) {
        LocalDate today = today();
        return purchaseOrderRepository.findValidatedBetween(from, to).stream()
                .map(order -> PurchaseOrderMapper.toSummary(order, today))
                .toList();
    }

    /**
     * Quantité d'un produit déjà commandée et pas encore livrée (commandé − reçu sur les bons validés ou
     * partiellement reçus) : même règle « déjà en commande » que les propositions. 0 si rien n'est attendu.
     */
    public long quantityOnOrder(Long productId) {
        return purchaseOrderLineRepository.sumQuantityOnOrderByProduct(PurchaseOrderStatus.AWAITING_DELIVERY).stream()
                .filter(quantity -> quantity.productId().equals(productId))
                .mapToLong(QuantityOnOrder::quantity)
                .sum();
    }

    /**
     * Crée à la main un brouillon vide pour un fournisseur ; l'utilisateur connecté en est l'auteur.
     * Refusé (409) si le fournisseur a déjà un bon en préparation (brouillon ou à approuver) : le seuil
     * d'approbation s'applique par bon, et deux bons en préparation permettraient de découper une grosse
     * commande en petits bons validés sans approbation.
     *
     * Même verrou que la génération des propositions : deux créations simultanées (double clic), ou une
     * création pendant une génération, s'exécutent l'une après l'autre, et la seconde voit le bon de la première.
     */
    @Transactional
    public PurchaseOrderDetail create(Long supplierId, String username) {
        Supplier supplier = supplierService.getSupplier(supplierId);
        purchaseOrderRepository.acquireTransactionLock(OrderProposalService.PROPOSAL_LOCK_KEY);
        requireNoOrderInPreparation(supplier);
        return toDetail(createDraft(supplier, userService.getByUsername(username)));
    }

    /**
     * Le bon cité est le brouillon s'il y en a un (c'est lui qu'on complète), sinon le bon à approuver.
     * La génération des propositions, elle, peut ajouter un brouillon à côté d'un bon à approuver (voir
     * OrderProposalService) : elle ne passe pas par cette méthode.
     */
    private void requireNoOrderInPreparation(Supplier supplier) {
        List<PurchaseOrder> inPreparation = purchaseOrderRepository.findBySupplierIdAndStatusInOrderByCreatedAtDescIdDesc(
                supplier.getId(), PurchaseOrderStatus.IN_PREPARATION);
        if (inPreparation.isEmpty()) {
            return;
        }
        PurchaseOrder existing = inPreparation.stream()
                .filter(order -> order.getStatus() == PurchaseOrderStatus.DRAFT)
                .findFirst()
                .orElse(inPreparation.getFirst());
        String advice = existing.getStatus() == PurchaseOrderStatus.DRAFT
                ? "complétez-le plutôt que d'en créer un second."
                : "attendez la décision du responsable ou retirez la demande pour le compléter, plutôt que d'en "
                        + "créer un second.";
        throw new BusinessRuleException("Le fournisseur " + supplier.getName() + " a déjà un bon en préparation ("
                + existing.getReference() + ", " + existing.getStatus().getLabel() + ") : " + advice);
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

    /** Annule un bon validé dont rien n'a encore été reçu (route réservée au responsable, voir SecurityConfig). */
    @Transactional
    public PurchaseOrderDetail cancel(Long id) {
        PurchaseOrder order = getOrderForUpdate(id);
        order.cancel();
        return toDetail(order);
    }

    /**
     * Supprime un brouillon et ses lignes. Un bon validé reste dans l'historique : il ne peut qu'être annulé
     * (cancel), action réservée au responsable.
     */
    @Transactional
    public void delete(Long id) {
        PurchaseOrder order = getOrderForUpdate(id);
        order.requireDraft();
        purchaseOrderRepository.delete(order);
    }

    /**
     * Crée et enregistre un brouillon vide, numéroté BC-AAAA-NNNN (année en cours, numéro de la séquence).
     * Utilisé par la création manuelle et par les propositions automatiques (OrderProposalService), y compris
     * celles que l'assistant IA déclenche pour un fournisseur (generateProposalsForSupplier).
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
     * Utilisée aussi par ReceptionService (réception et solde) et PurchaseOrderApprovalService (validation,
     * soumission, approbation, refus, retrait), qui modifient le bon dans leur propre transaction.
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

    /** Nombre de lignes et montant de chaque bon, en une requête agrégée (aucune si la page est vide). */
    private Map<Long, OrderLineTotals> lineTotalsOf(List<PurchaseOrder> orders) {
        if (orders.isEmpty()) {
            return Map.of();
        }
        List<Long> orderIds = orders.stream().map(PurchaseOrder::getId).toList();
        return purchaseOrderLineRepository.sumTotalsByOrder(orderIds).stream()
                .collect(Collectors.toMap(OrderLineTotals::orderId, Function.identity()));
    }

    /**
     * Motif LIKE « contient » pour la recherche : minuscules (la requête compare avec lower(...)), et les
     * caractères spéciaux du LIKE (% et _) échappés, pour qu'ils soient cherchés tels quels. null = pas de filtre.
     */
    private static String containsPattern(String search) {
        String text = blankToNull(search);
        if (text == null) {
            return null;
        }
        String escaped = text.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    /**
     * Détail d'un bon déjà chargé, avec le seuil d'approbation. Public : la réception et le circuit
     * d'approbation construisent leur réponse ici, le seuil n'est ainsi transmis qu'à un seul endroit.
     */
    public PurchaseOrderDetail toDetail(PurchaseOrder order) {
        return PurchaseOrderMapper.toDetail(order, today(), approvalThreshold);
    }

    private static ResourceNotFoundException orderNotFound(Long id) {
        return new ResourceNotFoundException("Bon de commande introuvable (id " + id + ")");
    }
}
