package be.makerhub.stock.dto;

import java.time.Instant;

import be.makerhub.stock.MovementType;

/**
 * Mouvement tel qu'il est renvoyé par l'API. Référence, nom et unité du produit sont inclus pour que
 * l'historique s'affiche sans second appel. createdAt est un instant ISO-8601 en UTC (ex. 2026-11-10T08:15:00Z) ;
 * createdByName vaut null si l'auteur est inconnu (compte supprimé ou donnée système).
 */
public record StockMovementResponse(
        Long id,
        Long productId,
        String productSku,
        String productName,
        String unit,
        MovementType type,
        int quantity,
        int stockAfter,
        String reason,
        Instant createdAt,
        String createdByName) {
}
