package be.makerhub.dashboard.dto;

import java.util.List;

import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Tableau de bord complet, renvoyé en une seule réponse pour que la page s'affiche avec un seul appel.
 * Les listes réutilisent les DTO des prévisions et des bons de commande : même format que leurs pages.
 *
 * @param counters         compteurs de synthèse
 * @param criticalProducts prévisions dont le statut n'est pas OK, les plus urgentes d'abord (10 au plus)
 * @param ordersInProgress bons validés ou partiellement reçus, par date de livraison prévue croissante
 * @param lateDeliveries   bons en retard, les plus anciens d'abord
 */
public record DashboardResponse(
        DashboardCounters counters,
        List<ForecastResponse> criticalProducts,
        List<PurchaseOrderSummary> ordersInProgress,
        List<PurchaseOrderSummary> lateDeliveries) {
}
