package be.makerhub.product;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.product.dto.ProductRequest;
import be.makerhub.product.dto.ProductResponse;

/**
 * Gestion du catalogue de produits, accessible à tout utilisateur connecté (magasinier et responsable).
 */
@Tag(name = "Produits", description = "Consultation et gestion du catalogue (le stock se modifie via les mouvements)")
@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @Operation(summary = "Lister les produits (triés par nom), avec recherche facultative")
    @GetMapping
    public List<ProductResponse> findAll(
            @Parameter(description = "Texte cherché dans la référence ou le nom, sans tenir compte de la casse")
            @RequestParam(required = false) String search) {
        return productService.findAll(search);
    }

    @Operation(summary = "Consulter un produit")
    @GetMapping("/{id}")
    public ProductResponse findById(@PathVariable Long id) {
        return productService.findById(id);
    }

    @Operation(summary = "Créer un produit (stock initial à 0)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductResponse create(@Valid @RequestBody ProductRequest request) {
        return productService.create(request);
    }

    @Operation(summary = "Modifier un produit (le stock actuel n'est pas modifiable ici)")
    @PutMapping("/{id}")
    public ProductResponse update(@PathVariable Long id, @Valid @RequestBody ProductRequest request) {
        return productService.update(id, request);
    }

    @Operation(summary = "Supprimer un produit",
            description = "409 si le produit a des mouvements de stock ou figure dans des bons de commande (historique).")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        productService.delete(id);
    }
}
