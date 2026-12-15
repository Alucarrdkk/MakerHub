package be.makerhub.supplier;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.supplier.dto.SupplierRequest;
import be.makerhub.supplier.dto.SupplierResponse;

/**
 * Fournisseurs : lecture pour tout utilisateur connecté, écriture (création, modification, suppression)
 * réservée au responsable, voir SecurityConfig. Changer la liste des fournisseurs engage l'atelier.
 */
@Tag(name = "Fournisseurs", description = "Consultation des fournisseurs (tous les utilisateurs) et gestion "
        + "(création, modification, suppression : responsable uniquement, 403 pour un magasinier)")
@RestController
@RequestMapping("/api/suppliers")
public class SupplierController {

    private final SupplierService supplierService;

    public SupplierController(SupplierService supplierService) {
        this.supplierService = supplierService;
    }

    @Operation(summary = "Lister les fournisseurs (triés par nom)")
    @GetMapping
    public List<SupplierResponse> findAll() {
        return supplierService.findAll();
    }

    @Operation(summary = "Consulter un fournisseur")
    @GetMapping("/{id}")
    public SupplierResponse findById(@PathVariable Long id) {
        return supplierService.findById(id);
    }

    @Operation(summary = "Créer un fournisseur")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierResponse create(@Valid @RequestBody SupplierRequest request) {
        return supplierService.create(request);
    }

    @Operation(summary = "Modifier un fournisseur")
    @PutMapping("/{id}")
    public SupplierResponse update(@PathVariable Long id, @Valid @RequestBody SupplierRequest request) {
        return supplierService.update(id, request);
    }

    @Operation(summary = "Supprimer un fournisseur",
            description = "409 si le fournisseur a encore des produits ou s'il a des bons de commande (historique).")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        supplierService.delete(id);
    }
}
