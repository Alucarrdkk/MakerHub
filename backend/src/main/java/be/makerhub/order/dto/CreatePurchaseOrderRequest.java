package be.makerhub.order.dto;

import jakarta.validation.constraints.NotNull;

/** Données reçues pour créer à la main un bon de commande vide (brouillon). */
public record CreatePurchaseOrderRequest(
        @NotNull(message = "Le fournisseur est obligatoire")
        Long supplierId) {
}
