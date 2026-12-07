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
import be.makerhub.settings.AppSettingsService;
import be.makerhub.supplier.SupplierService;
import be.makerhub.user.User;
import be.makerhub.user.UserService;

/**
 * Génération automatique des propositions de commande.
 *
 * Pour chaque produit dont la prévision n'est pas OK (rupture, critique, à commander), on calcule la quantité
 * à commander (OrderQuantityCalculator) en déduisant ce qui est déjà en commande. Les lignes sont regroupées
 * par fournisseur : dans le brouillon le plus récent du fournisseur s'il en a un, sinon dans un nouveau brouillon.
 * Un produit déjà présent dans un brouillon OU dans un bon à approuver est ignoré : le magasinier ajuste ce
 * bon, et relancer la génération ne crée jamais de doublon. Un bon à approuver n'est jamais complété.
 *
 * Trois points d'entrée, un seul moteur : la génération pour tous les fournisseurs (page Bons de commande),
 * la génération pour UN fournisseur (seule écriture permise à l'assistant IA), et l'aperçu en lecture seule
 * (assistant IA, rapport hebdomadaire), qui calcule les mêmes quantités sans rien enregistrer.
 *
 * Deux générations simultanées (deux magasiniers, double clic, assistant IA) sont exécutées l'une après
 * l'autre grâce à un verrou PostgreSQL pris en tout début de transaction (voir PROPOSAL_LOCK_KEY). Les bons en
 * préparation sont ensuite verrouillés eux aussi (SELECT … FOR UPDATE) : aucune validation ni soumission ne peut
 * les modifier pendant la génération. Ce même verrou sert à la création manuelle d'un bon (PurchaseOrderService).
 *
 * Un fournisseur qui n'a qu'un bon à approuver reçoit un NOUVEAU brouillon pour ses autres produits à commander :
 * la génération répond à un besoin calculé et ne doit pas attendre la décision du responsable. La création
 * manuelle, elle, est refusée dans ce cas (pas de découpage volontaire d'une commande en petits bons).
 *
 * Lectures en nombre constant, quel que soit le nombre de produits : verrou (1), bons en préparation verrouillés
 * puis leurs lignes (2), quantités en commande (1), auteur (1), paramètres de gestion (1, relus ensuite depuis la
 * transaction), prévisions (3 : produits, sorties sur 30 jours, sorties sur 7 jours).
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
    // Couverture des quantités proposées, réglable par le responsable
    private final AppSettingsService appSettingsService;
    private final Clock clock;

    public OrderProposalService(ForecastService forecastService, PurchaseOrderRepository purchaseOrderRepository,
                                PurchaseOrderLineRepository purchaseOrderLineRepository,
                                PurchaseOrderService purchaseOrderService, SupplierService supplierService,
                                UserService userService, AppSettingsService appSettingsService, Clock clock) {
        this.forecastService = forecastService;
        this.purchaseOrderRepository = purchaseOrderRepository;
        this.purchaseOrderLineRepository = purchaseOrderLineRepository;
        this.purchaseOrderService = purchaseOrderService;
        this.supplierService = supplierService;
        this.userService = userService;
        this.appSettingsService = appSettingsService;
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
        Set<Long> plannedProducts = productsIn(ordersInPreparation());
        int coverageDays = coverageDays();
        return candidates().stream()
                .map(candidate -> toPreview(candidate,
                        quantitiesOnOrder.getOrDefault(candidate.product().getId(), 0L),
                        plannedProducts.contains(candidate.product().getId()), coverageDays))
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
        // Puis les bons en préparation eux-mêmes, AVANT de les lire : sinon un autre poste pourrait valider ou
        // soumettre un brouillon pendant le calcul des prévisions, et la génération y ajouterait quand même ses
        // lignes (bon validé au-delà du seuil sans approbation, ou bon à approuver dont le montant change)
        List<PurchaseOrder> ordersInPreparation = lockOrdersInPreparation();
        User author = userService.getByUsername(username);
        Map<Long, Long> quantitiesOnOrder = quantitiesOnOrder();
        Map<Long, PurchaseOrder> draftBySupplier = mostRecentDraftBySupplier(ordersInPreparation);
        Set<Long> plannedProducts = productsIn(ordersInPreparation);
        int coverageDays = coverageDays();

        // LinkedHashSet : chaque bon une seule fois, dans l'ordre où il a reçu sa première ligne
        Set<PurchaseOrder> touchedOrders = new LinkedHashSet<>();
        int createdLineCount = 0;
        for (ProductForecast candidate : candidates()) {
            Product product = candidate.product();
            if (!scope.test(candidate) || plannedProducts.contains(product.getId())) {
                continue;
            }
            long onOrder = quantitiesOnOrder.getOrDefault(product.getId(), 0L);
            OrderQuantity result = calculateQuantity(candidate, onOrder, coverageDays);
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

    /** Couverture en vigueur, lue une fois par génération ou aperçu : toutes les lignes utilisent la même. */
    private int coverageDays() {
        return appSettingsService.current().coverageDays();
    }

    private static OrderQuantity calculateQuantity(ProductForecast candidate, long quantityOnOrder, int coverageDays) {
        Product product = candidate.product();
        return OrderQuantityCalculator.calculate(
                candidate.forecast().averageDailyConsumption(),
                product.getSupplier().getLeadTimeDays(),
                coverageDays,
                product.getMinThreshold(),
                product.getCurrentStock(),
                quantityOnOrder,
                product.getPackSize());
    }

    /** Même calcul et même justification que la génération : l'aperçu ne peut pas s'en écarter. */
    private static ProposalPreview toPreview(ProductForecast candidate, long quantityOnOrder, boolean alreadyInDraft,
                                             int coverageDays) {
        Product product = candidate.product();
        OrderQuantity result = calculateQuantity(candidate, quantityOnOrder, coverageDays);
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

    /**
     * Bons pas encore envoyés au fournisseur (brouillons et bons à approuver), du plus récent au plus ancien :
     * leurs produits sont déjà prévus, la génération ne les propose donc pas une seconde fois (une requête).
     */
    private List<PurchaseOrder> ordersInPreparation() {
        return purchaseOrderRepository.findByStatusesNewestFirst(PurchaseOrderStatus.IN_PREPARATION);
    }

    /**
     * Mêmes bons, mais VERROUILLÉS jusqu'à la fin de la génération (même principe que getOrderForUpdate) :
     * leur statut, lu après le verrou, est le statut réel et ne peut plus changer pendant la génération.
     * Deux requêtes : le verrou (sans jointure, refusée par PostgreSQL), puis les lignes de ces seuls bons.
     * Un brouillon créé par un autre poste entre les deux n'est pas repris (il n'est pas verrouillé).
     */
    private List<PurchaseOrder> lockOrdersInPreparation() {
        List<Long> lockedIds = purchaseOrderRepository.lockByStatuses(PurchaseOrderStatus.IN_PREPARATION).stream()
                .map(PurchaseOrder::getId)
                .toList();
        return lockedIds.isEmpty() ? List.of() : purchaseOrderRepository.findByIdsNewestFirst(lockedIds);
    }

    /**
     * Brouillon à compléter de chaque fournisseur : le plus récent (les bons arrivent du plus récent au plus
     * ancien, putIfAbsent garde donc le premier). Seul un DRAFT est retenu : un bon à approuver n'est plus
     * modifiable ; si un fournisseur n'a qu'un bon à approuver, un nouveau brouillon sera créé pour ses autres produits.
     */
    private static Map<Long, PurchaseOrder> mostRecentDraftBySupplier(List<PurchaseOrder> orders) {
        Map<Long, PurchaseOrder> draftBySupplier = new HashMap<>();
        for (PurchaseOrder order : orders) {
            if (order.getStatus() == PurchaseOrderStatus.DRAFT) {
                draftBySupplier.putIfAbsent(order.getSupplier().getId(), order);
            }
        }
        return draftBySupplier;
    }

    private static Set<Long> productsIn(List<PurchaseOrder> orders) {
        Set<Long> productIds = new HashSet<>();
        for (PurchaseOrder order : orders) {
            order.getLines().forEach(line -> productIds.add(line.getProduct().getId()));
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
