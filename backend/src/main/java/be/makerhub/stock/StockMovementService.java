package be.makerhub.stock;

import static be.makerhub.common.TextNormalizer.blankToNull;

import jakarta.persistence.EntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.PageResponse;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.product.Product;
import be.makerhub.product.ProductRepository;
import be.makerhub.product.ProductService;
import be.makerhub.stock.dto.StockMovementRequest;
import be.makerhub.stock.dto.StockMovementResponse;
import be.makerhub.user.User;
import be.makerhub.user.UserRepository;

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

    /** Taille de page maximale : protège la base et le navigateur d'une demande démesurée. */
    static final int MAX_PAGE_SIZE = 100;

    private final StockMovementRepository stockMovementRepository;
    private final ProductRepository productRepository;
    private final ProductService productService;
    private final UserRepository userRepository;
    // Sert uniquement à relire le produit après la mise à jour de son stock (refresh)
    private final EntityManager entityManager;

    public StockMovementService(StockMovementRepository stockMovementRepository,
                                ProductRepository productRepository,
                                ProductService productService,
                                UserRepository userRepository,
                                EntityManager entityManager) {
        this.stockMovementRepository = stockMovementRepository;
        this.productRepository = productRepository;
        this.productService = productService;
        this.userRepository = userRepository;
        this.entityManager = entityManager;
    }

    /** Historique du plus récent au plus ancien ; productId et type sont des filtres facultatifs (null = tous). */
    public PageResponse<StockMovementResponse> search(Long productId, MovementType type, int page, int size) {
        // Valeurs hors bornes ramenées dans l'intervalle permis plutôt que refusées
        PageRequest pageRequest = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        return PageResponse.from(stockMovementRepository.search(productId, type, pageRequest)
                .map(StockMovementMapper::toResponse));
    }

    /**
     * Enregistre un mouvement et met à jour le stock, dans une seule transaction : si une étape échoue,
     * rien n'est enregistré (ni le mouvement, ni le changement de stock).
     *
     * Peut être appelée depuis une transaction existante (ex. réception d'un bon de commande) : elle s'y
     * joint, et les entités déjà chargées par l'appelant restent gérées par Hibernate (seul le produit
     * concerné est relu).
     *
     * Le stock est modifié EN PREMIER, par une requête atomique qui refuse un stock négatif
     * (voir ProductRepository.addToStock) : la ligne du produit reste ensuite verrouillée jusqu'à la fin
     * de la transaction, ce qui empêche deux mouvements simultanés de se marcher dessus.
     */
    @Transactional
    public StockMovementResponse create(StockMovementRequest request, String username) {
        int delta = request.type().signedQuantity(request.quantity());
        boolean stockUpdated = productRepository.addToStock(request.productId(), delta) == 1;

        // getProduct lève l'erreur 404 si le produit n'existe pas. Sinon, le produit a pu être chargé
        // AVANT l'UPDATE (il est alors en mémoire avec l'ancien stock) : refresh relit sa ligne en base,
        // et uniquement la sienne. On obtient ainsi le stock réel, pour le message 409 comme pour stockAfter.
        Product product = productService.getProduct(request.productId());
        entityManager.refresh(product);
        if (!stockUpdated) {
            throw new BusinessRuleException("Stock insuffisant : " + product.getCurrentStock() + " disponible(s)");
        }

        StockMovement movement = new StockMovement(
                product,
                request.type(),
                request.quantity(),
                product.getCurrentStock(),
                blankToNull(request.reason()),
                getAuthor(username));
        return StockMovementMapper.toResponse(stockMovementRepository.save(movement));
    }

    private User getAuthor(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("Utilisateur introuvable : " + username));
    }
}
