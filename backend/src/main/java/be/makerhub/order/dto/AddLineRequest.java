package be.makerhub.order.dto;

import static be.makerhub.common.QuantityLimits.MAX_QUANTITY;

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

        // Borne haute commune à toutes les quantités (voir QuantityLimits)
        @NotNull(message = "La quantité est obligatoire")
        @Min(value = 1, message = "La quantité doit être d'au moins 1")
        @Max(value = MAX_QUANTITY, message = "La quantité ne peut pas dépasser 1 000 000")
        Integer quantity) {
}
