package be.makerhub.stock;

import be.makerhub.stock.dto.StockMovementResponse;
import be.makerhub.user.User;

/**
 * Conversion entité → DTO, écrite à la main pour rester simple à lire.
 * Lit le produit et l'auteur : l'appelant doit donc être dans une transaction, ou les avoir chargés
 * avec le mouvement (@EntityGraph).
 */
public final class StockMovementMapper {

    private StockMovementMapper() {
    }

    public static StockMovementResponse toResponse(StockMovement movement) {
        User author = movement.getCreatedBy();
        return new StockMovementResponse(
                movement.getId(),
                movement.getProduct().getId(),
                movement.getProduct().getSku(),
                movement.getProduct().getName(),
                movement.getProduct().getUnit(),
                movement.getType(),
                movement.getQuantity(),
                movement.getStockAfter(),
                movement.getReason(),
                movement.getCreatedAt(),
                author == null ? null : author.getFullName());
    }
}
