package be.makerhub.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Données reçues pour ajouter un produit à un brouillon. Le prix unitaire n'est pas transmis :
 * c'est le prix actuel du produit, figé dans la ligne.
 */
public record AddLineRequest(
        @NotNull(message = "Le produit est obligatoire")
        Long productId,

        // Borne haute identique à celle des mouvements de stock (colonne INTEGER)
        @NotNull(message = "La quantité est obligatoire")
        @Min(value = 1, message = "La quantité doit être d'au moins 1")
        @Max(value = 1_000_000, message = "La quantité ne peut pas dépasser 1 000 000")
        Integer quantity) {
}
