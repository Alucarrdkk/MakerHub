package be.makerhub.stock;

import static be.makerhub.common.TextNormalizer.blankToNull;

import java.time.Instant;
import java.util.List;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.PageResponse;
import be.makerhub.common.Pagination;
import be.makerhub.notification.NotificationService;
import be.makerhub.product.Product;
import be.makerhub.product.ProductRepository;
import be.makerhub.product.ProductService;
import be.makerhub.stock.dto.StockMovementRequest;
import be.makerhub.stock.dto.StockMovementResponse;
import be.makerhub.user.UserService;

/**
 * Règles métier des mouvements de stock. C'est le SEUL endroit de l'application qui modifie
 * le stock d'un produit : chaque changement de stock laisse ainsi une trace dans l'historique.
 *
 * Volontairement, il n'y a ni modification ni suppression de mouvement : pour la traçabilité,
 * une erreur de saisie se corrige par un mouvement inverse.
 */
@Service
@Transactional(readOnly = true)
public class StockMovementService {

    private final StockMovementRepository stockMovementRepository;
    private final ProductRepository productRepository;
    private final ProductService productService;
    private final UserService userService;
    // Alerte « seuil minimum atteint », créée dans la même transaction que le mouvement
    private final NotificationService notificationService;
    // Sert uniquement à relire le produit après la mise à jour de son stock (refresh)
    private final EntityManager entityManager;

    public StockMovementService(StockMovementRepository stockMovementRepository,
                                ProductRepository productRepository,
                                ProductService productService,
                                UserService userService,
                                NotificationService notificationService,
                                EntityManager entityManager) {
        this.stockMovementRepository = stockMovementRepository;
        this.productRepository = productRepository;
        this.productService = productService;
        this.userService = userService;
        this.notificationService = notificationService;
        this.entityManager = entityManager;
    }

    /** Historique du plus récent au plus ancien ; productId et type sont des filtres facultatifs (null = tous). */
    public PageResponse<StockMovementResponse> search(Long productId, MovementType type, int page, int size) {
        return PageResponse.from(stockMovementRepository.search(productId, type, Pagination.pageRequest(page, size))
                .map(StockMovementMapper::toResponse));
    }

    /**
     * Entrées et sorties de chaque produit ayant bougé pendant la période [from, to[, triés par nom
     * (bilan du rapport hebdomadaire). Une seule requête agrégée, quel que soit le nombre de mouvements.
     */
    public List<ProductMovementTotals> totalsBetween(Instant from, Instant to) {
        return stockMovementRepository.sumTotalsByProductBetween(from, to);
    }

    /** Mouvement saisi par un utilisateur via l'API (formulaire des mouvements de stock). */
    @Transactional
    public StockMovementResponse create(StockMovementRequest request, String username) {
        return recordMovement(request.productId(), request.type(), request.quantity(), request.reason(), username);
    }

    /**
     * Enregistre un mouvement et met à jour le stock, dans une seule transaction : si une étape échoue,
     * rien n'est enregistré (ni le mouvement, ni le changement de stock).
     * Paramètres métier plutôt qu'un DTO HTTP : c'est le point d'entrée commun de tout ce qui modifie
     * le stock (saisie manuelle, réception d'un bon de commande, assistant IA).
     *
     * Peut être appelée depuis une transaction existante (ex. réception d'un bon de commande) : elle s'y
     * joint, et les entités déjà chargées par l'appelant restent gérées par Hibernate (seul le produit
     * concerné est relu).
     *
     * Le stock est modifié EN PREMIER, par une requête atomique qui refuse un stock négatif
     * (voir ProductRepository.addToStock) : la ligne du produit reste ensuite verrouillée jusqu'à la fin
     * de la transaction, ce qui empêche deux mouvements simultanés de se marcher dessus.
     *
     * Une sortie qui fait passer le stock au seuil minimum (ou en dessous) crée une notification, dans
     * la même transaction : si le mouvement est annulé, la notification l'est aussi.
     *
     * @param quantity quantité toujours positive : c'est le type qui donne le sens du mouvement
     * @param reason   motif facultatif (vide ou blanc → null)
     * @param username utilisateur connecté, auteur du mouvement
     */
    @Transactional
    public StockMovementResponse recordMovement(Long productId, MovementType type, int quantity, String reason,
                                                String username) {
        int delta = type.signedQuantity(quantity);
        boolean stockUpdated = productRepository.addToStock(productId, delta) == 1;

        // getProduct lève l'erreur 404 si le produit n'existe pas. Sinon, le produit a pu être chargé
        // AVANT l'UPDATE (il est alors en mémoire avec l'ancien stock) : refresh relit sa ligne en base,
        // et uniquement la sienne. On obtient ainsi le stock réel, pour le message 409 comme pour stockAfter.
        Product product = productService.getProduct(productId);
        entityManager.refresh(product);
        if (!stockUpdated) {
            throw new BusinessRuleException("Stock insuffisant : " + product.getCurrentStock() + " disponible(s)");
        }
        // Stock avant = stock relu − variation : valeur exacte, car la ligne du produit est verrouillée par
        // l'UPDATE jusqu'à la fin de la transaction (aucun autre mouvement n'a pu s'intercaler entre les deux)
        int stockBefore = product.getCurrentStock() - delta;
        notificationService.notifyIfThresholdReached(product, stockBefore);

        StockMovement movement = new StockMovement(
                product,
                type,
                quantity,
                product.getCurrentStock(),
                blankToNull(reason),
                userService.getByUsername(username));
        return StockMovementMapper.toResponse(stockMovementRepository.save(movement));
    }
}
