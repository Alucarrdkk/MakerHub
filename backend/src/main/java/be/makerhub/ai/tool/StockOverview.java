package be.makerhub.ai.tool;

/**
 * Résultat de l'outil getStockOverview : les compteurs du tableau de bord (notifications non lues : celles
 * visibles par le rôle de l'utilisateur connecté).
 */
public record StockOverview(
        long outOfStock,
        long critical,
        long toOrder,
        long draftOrders,
        long pendingApprovalOrders,
        long ordersAwaitingDelivery,
        long lateDeliveries,
        long unreadNotifications) {
}
