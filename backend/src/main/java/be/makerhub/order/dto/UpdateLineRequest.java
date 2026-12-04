package be.makerhub.order.dto;

import static be.makerhub.common.QuantityLimits.MAX_QUANTITY;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Nouvelle quantité d'une ligne de brouillon (la justification éventuelle est conservée). */
public record UpdateLineRequest(
        @NotNull(message = "La quantité est obligatoire")
        @Min(value = 1, message = "La quantité doit être d'au moins 1")
        @Max(value = MAX_QUANTITY, message = "La quantité ne peut pas dépasser 1 000 000")
        Integer quantity) {
}
