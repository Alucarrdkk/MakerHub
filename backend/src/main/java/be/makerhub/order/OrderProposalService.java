package be.makerhub.order;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.order.dto.ProposalResponse;
import be.makerhub.product.Product;
import be.makerhub.supplier.SupplierService;
import be.makerhub.user.User;
import be.makerhub.user.UserService;

/**
 * Génération automatique des propositions de commande.
 *
 * Pour chaque produit dont la prévision n'est pas OK (rupture, critique, à commander), on calcule la quantité
 * à commander (OrderQuantityCalculator) en déduisant ce qui est déjà en commande. Les lignes sont regroupées
 * par fournisseur : dans le brouillon le plus récent du fournisseur s'il en a un, sinon dans un nouveau brouillon.
 * Un produit déjà présent dans un brouillon est ignoré : le magasinier ajuste ce brouillon, et relancer
 * la génération ne crée jamais de doublon.
 *
 * Trois points d'entrée, un seul moteur : la génération pour tous les fournisseurs (page Bons de commande),
 * la génération pour UN fournisseur (seule écriture permise à l'assistant IA), et l'aperçu en lecture seule
 * (assistant IA, rapport hebdomadaire), qui calcule les mêmes quantités sans rien enregistrer.
 *
 * Deux générations simultanées (deux magasiniers, double clic, assistant IA) sont exécutées l'une après
 * l'autre grâce à un verrou PostgreSQL pris en tout début de transaction (voir PROPOSAL_LOCK_KEY).
 *
 * Lectures en nombre constant, quel que soit le nombre de produits : verrou (1), quantités en commande (1),
 * brouillons existants (1), auteur (1), prévisions (3 : produits, sorties sur 30 jours, sorties sur 7 jours).
 * S'y ajoutent les écritures : par nouveau brouillon, un numéro de séquence et un INSERT ; un INSERT par ligne.
 */
@Service
public class OrderProposalService {

    /**
     * Clé du verrou PostgreSQL (pg_advisory_xact_lock) qui sérialise les générations. Sans lui, deux générations
     * simultanées liraient toutes deux « aucun brouillon » et créeraient chacune un brouillon avec les mêmes
     * produits. Avec lui, la seconde attend la fin de la première, puis voit ses brouillons et n'ajoute rien
     * en double. Valeur arbitraire, mais propre à cet usage : elle ne doit servir à aucun autre verrou.
     */
    static final long PROPOSAL_LOCK_KEY = 5_001L;

    private final ForecastService forecastService;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PurchaseOrderLineRepository purchaseOrderLineRepository;
    private final PurchaseOrderService purchaseOrderService;
    private final SupplierService supplierService;
    private final UserService userService;
    private final Clock clock;

    public OrderProposalService(ForecastService forecastService, PurchaseOrderRepository purchaseOrderRepository,
                                PurchaseOrderLineRepository purchaseOrderLineRepository,
                                PurchaseOrderService purchaseOrderService, SupplierService supplierService,
                                UserService userService, Clock clock) {
        this.forecastService = forecastService;
        this.purchaseOrderRepository = purchaseOrderRepository;
        this.purchaseOrderLineRepository = purchaseOrderLineRepository;
        this.purchaseOrderService = purchaseOrderService;
        this.supplierService = supplierService;
        this.userService = userService;
        this.clock = clock;
    }

    /**
     * Génère les propositions et renvoie les bons créés ou complétés (liste vide et 0 si rien à proposer).
     * Une seule transaction : en cas d'erreur, aucun bon n'est créé ni modifié.
     *
     * @param username utilisateur connecté, auteur des nouveaux brouillons
     */
    @Transactional
    public ProposalResponse generateProposals(String username) {
        return generate(username, candidate -> true);
    }

    /**
     * Même génération, limitée aux produits d'UN fournisseur : c'est la seule écriture permise à l'assistant IA.
     * Mêmes règles et même verrou que generateProposals : le brouillon existant du fournisseur est complété,
     * un produit déjà en brouillon est ignoré. Le bon reste un brouillon, que le magasinier vérifie et valide.
     *
     * @throws be.makerhub.common.ResourceNotFoundException (404) si le fournisseur n'existe pas
     */
    @Transactional
    public ProposalResponse generateProposalsForSupplier(Long supplierId, String username) {
        supplierService.getSupplier(supplierId);
        return generate(username, candidate -> supplierId.equals(candidate.product().getSupplier().getId()));
    }

    /**
     * Aperçu des propositions SANS RIEN ÉCRIRE : pour chaque produit à réapprovisionner (prévision non OK),
     * la quantité que la génération proposerait maintenant, avec sa justification ; 0 si le besoin est déjà
     * couvert (stock et commandes en cours). Pas de verrou : c'est une simple lecture, dont le résultat
     * change dès qu'un mouvement ou une commande est enregistré. Ordre : nom du produit.
     */
    @Transactional(readOnly = true)
    public List<ProposalPreview> previewProposals() {
        Map<Long, Long> quantitiesOnOrder = quantitiesOnOrder();
        Set<Long> productsInDrafts = productsIn(purchaseOrderRepository.findDraftsNewestFirst());
        return candidates().stream()
                .map(candidate -> toPreview(candidate,
                        quantitiesOnOrder.getOrDefault(candidate.product().getId(), 0L),
                        productsInDrafts.contains(candidate.product().getId())))
                .toList();
    }

    /**
     * Moteur commun des générations : seuls les produits acceptés par le filtre (scope) sont proposés.
     * Le verrou est pris pour toute génération, même limitée à un fournisseur : deux générations simultanées
     * ne peuvent donc jamais ajouter deux fois le même produit.
     */
    private ProposalResponse generate(String username, Predicate<ProductForecast> scope) {
        // EN PREMIER : tout ce qui est lu ensuite (brouillons, commandes en cours) inclut donc le travail
        // d'une génération concurrente terminée entre-temps
        purchaseOrderRepository.acquireTransactionLock(PROPOSAL_LOCK_KEY);
        User author = userService.getByUsername(username);
        Map<Long, Long> quantitiesOnOrder = quantitiesOnOrder();
        List<PurchaseOrder> drafts = purchaseOrderRepository.findDraftsNewestFirst();
        Map<Long, PurchaseOrder> draftBySupplier = mostRecentDraftBySupplier(drafts);
        Set<Long> productsInDrafts = productsIn(drafts);

        // LinkedHashSet : chaque bon une seule fois, dans l'ordre où il a reçu sa première ligne
        Set<PurchaseOrder> touchedOrders = new LinkedHashSet<>();
        int createdLineCount = 0;
        for (ProductForecast candidate : candidates()) {
            Product product = candidate.product();
            if (!scope.test(candidate) || productsInDrafts.contains(product.getId())) {
                continue;
            }
            long onOrder = quantitiesOnOrder.getOrDefault(product.getId(), 0L);
            OrderQuantity result = calculateQuantity(candidate, onOrder);
            if (!result.isNeeded()) {
                continue;
            }
            PurchaseOrder order = draftBySupplier.computeIfAbsent(product.getSupplier().getId(),
                    supplierId -> purchaseOrderService.createDraft(product.getSupplier(), author));
            order.addLine(product, result.quantity(),
                    ProposalJustification.build(product, candidate.forecast(), onOrder, result));
            touchedOrders.add(order);
            createdLineCount++;
        }
        return toResponse(touchedOrders, createdLineCount);
    }

    /** Produits à réapprovisionner selon la prévision : tout statut autre que OK. */
    private List<ProductForecast> candidates() {
        return forecastService.calculateAll().stream()
                .filter(productForecast -> productForecast.forecast().status() != ForecastStatus.OK)
                .toList();
    }

    private static OrderQuantity calculateQuantity(ProductForecast candidate, long quantityOnOrder) {
        Product product = candidate.product();
        return OrderQuantityCalculator.calculate(
                candidate.forecast().averageDailyConsumption(),
                product.getSupplier().getLeadTimeDays(),
                product.getMinThreshold(),
                product.getCurrentStock(),
                quantityOnOrder,
                product.getPackSize());
    }

    /** Même calcul et même justification que la génération : l'aperçu ne peut pas s'en écarter. */
    private static ProposalPreview toPreview(ProductForecast candidate, long quantityOnOrder, boolean alreadyInDraft) {
        Product product = candidate.product();
        OrderQuantity result = calculateQuantity(candidate, quantityOnOrder);
        return new ProposalPreview(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getUnit(),
                product.getSupplier().getId(),
                product.getSupplier().getName(),
                quantityOnOrder,
                result.quantity(),
                ProposalJustification.build(product, candidate.forecast(), quantityOnOrder, result),
                alreadyInDraft);
    }

    /** Quantité restant à livrer par produit, sur les bons validés ou partiellement reçus (une requête). */
    private Map<Long, Long> quantitiesOnOrder() {
        return purchaseOrderLineRepository.sumQuantityOnOrderByProduct(PurchaseOrderStatus.AWAITING_DELIVERY).stream()
                .collect(Collectors.toMap(QuantityOnOrder::productId, QuantityOnOrder::quantity));
    }

    /** Les brouillons arrivent du plus récent au plus ancien : putIfAbsent garde le plus récent de chaque fournisseur. */
    private static Map<Long, PurchaseOrder> mostRecentDraftBySupplier(List<PurchaseOrder> drafts) {
        Map<Long, PurchaseOrder> draftBySupplier = new HashMap<>();
        for (PurchaseOrder draft : drafts) {
            draftBySupplier.putIfAbsent(draft.getSupplier().getId(), draft);
        }
        return draftBySupplier;
    }

    private static Set<Long> productsIn(List<PurchaseOrder> drafts) {
        Set<Long> productIds = new HashSet<>();
        for (PurchaseOrder draft : drafts) {
            draft.getLines().forEach(line -> productIds.add(line.getProduct().getId()));
        }
        return productIds;
    }

    private ProposalResponse toResponse(Set<PurchaseOrder> orders, int createdLineCount) {
        LocalDate today = LocalDate.now(clock);
        return new ProposalResponse(
                orders.stream().map(order -> PurchaseOrderMapper.toSummary(order, today)).toList(),
                createdLineCount);
    }
}
