package be.makerhub.order.dto;

import static be.makerhub.common.QuantityLimits.MAX_QUANTITY;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Quantité livrée MAINTENANT pour une ligne du bon (et non le cumul déjà reçu).
 * Le dépassement du reste à recevoir est vérifié par le bon lui-même (409), car il dépend des données en base.
 */
public record ReceptionLineRequest(
        @NotNull(message = "La ligne est obligatoire")
        Long lineId,

        // Borne haute commune à toutes les quantités (voir QuantityLimits)
        @NotNull(message = "La quantité est obligatoire")
        @Min(value = 1, message = "La quantité doit être d'au moins 1")
        @Max(value = MAX_QUANTITY, message = "La quantité ne peut pas dépasser 1 000 000")
        Integer quantity) {
}
