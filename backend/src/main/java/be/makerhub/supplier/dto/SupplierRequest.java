package be.makerhub.supplier.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Données reçues pour créer ou modifier un fournisseur.
 * E-mail et téléphone sont facultatifs : une chaîne vide est acceptée (@Email laisse passer "")
 * et enregistrée comme null par le service.
 * Integer plutôt que int pour le délai : un champ absent arrive null et déclenche @NotNull au lieu de valoir 0.
 * leadTimeDays est le délai habituel, proposé à la création d'un produit (aucun calcul ne l'utilise).
 */
public record SupplierRequest(
        @NotBlank(message = "Le nom est obligatoire")
        @Size(max = 100, message = "Le nom ne peut pas dépasser 100 caractères")
        String name,

        @Email(message = "L'adresse e-mail n'est pas valide")
        @Size(max = 150, message = "L'adresse e-mail ne peut pas dépasser 150 caractères")
        String email,

        @Size(max = 30, message = "Le téléphone ne peut pas dépasser 30 caractères")
        String phone,

        @NotNull(message = "Le délai de livraison est obligatoire")
        @Min(value = 0, message = "Le délai de livraison ne peut pas être négatif")
        @Max(value = 365, message = "Le délai de livraison ne peut pas dépasser 365 jours")
        Integer leadTimeDays) {
}
