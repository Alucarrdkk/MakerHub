package be.makerhub.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Refus d'un bon à approuver : le motif est obligatoire, il est affiché au magasinier sur le brouillon renvoyé.
 * 500 caractères au plus (taille de la colonne rejection_reason) ; le serveur retire les espaces autour.
 */
public record RejectPurchaseOrderRequest(
        @NotBlank(message = "Le motif du refus est obligatoire")
        @Size(max = 500, message = "Le motif ne peut pas dépasser 500 caractères")
        String reason) {
}
