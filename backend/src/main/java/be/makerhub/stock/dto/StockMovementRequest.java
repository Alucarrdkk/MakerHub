package be.makerhub.stock.dto;

import static be.makerhub.common.QuantityLimits.MAX_QUANTITY;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import be.makerhub.stock.MovementType;

/**
 * Données reçues pour enregistrer un mouvement de stock.
 * Un type inconnu (autre que IN ou OUT) est refusé dès la lecture du JSON (400).
 * Le motif est facultatif : une chaîne vide ou faite d'espaces est enregistrée comme null par le service.
 */
public record StockMovementRequest(
        @NotNull(message = "Le produit est obligatoire")
        Long productId,

        @NotNull(message = "Le type de mouvement est obligatoire")
        MovementType type,

        // Toujours positive : c'est le type qui donne le sens du mouvement.
        // Borne haute : une valeur énorme ferait dépasser la capacité de la colonne INTEGER du stock
        @NotNull(message = "La quantité est obligatoire")
        @Min(value = 1, message = "La quantité doit être d'au moins 1")
        @Max(value = MAX_QUANTITY, message = "La quantité ne peut pas dépasser 1 000 000")
        Integer quantity,

        @Size(max = 200, message = "Le motif ne peut pas dépasser 200 caractères")
        String reason) {
}
