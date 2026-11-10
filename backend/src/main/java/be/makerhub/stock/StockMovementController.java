package be.makerhub.stock;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.common.PageResponse;
import be.makerhub.stock.dto.StockMovementRequest;
import be.makerhub.stock.dto.StockMovementResponse;

/**
 * Mouvements de stock, accessibles à tout utilisateur connecté (magasinier et responsable).
 * Pas de PUT ni de DELETE : un mouvement enregistré est définitif (traçabilité) ;
 * une erreur se corrige par un mouvement inverse.
 */
@Tag(name = "Mouvements de stock", description = "Entrées et sorties : seule façon de modifier le stock d'un produit")
@RestController
@RequestMapping("/api/stock-movements")
public class StockMovementController {

    private final StockMovementService stockMovementService;

    public StockMovementController(StockMovementService stockMovementService) {
        this.stockMovementService = stockMovementService;
    }

    @Operation(summary = "Lister les mouvements (du plus récent au plus ancien), avec filtres facultatifs et pagination")
    @GetMapping
    public PageResponse<StockMovementResponse> search(
            @Parameter(description = "Ne garder que les mouvements de ce produit")
            @RequestParam(required = false) Long productId,
            @Parameter(description = "Ne garder que les entrées (IN) ou les sorties (OUT)")
            @RequestParam(required = false) MovementType type,
            @Parameter(description = "Numéro de page, à partir de 0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Nombre de mouvements par page (100 au maximum)")
            @RequestParam(defaultValue = "20") int size) {
        return stockMovementService.search(productId, type, page, size);
    }

    // L'utilisateur connecté est transmis au service : il est enregistré comme auteur du mouvement
    @Operation(summary = "Enregistrer une entrée ou une sortie de stock (refusée si le stock est insuffisant)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StockMovementResponse create(@Valid @RequestBody StockMovementRequest request,
                                        @AuthenticationPrincipal UserDetails currentUser) {
        return stockMovementService.create(request, currentUser.getUsername());
    }
}
