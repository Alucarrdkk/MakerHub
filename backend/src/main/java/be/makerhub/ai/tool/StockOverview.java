package be.makerhub.ai.tool;

/** Résultat de l'outil getStockOverview : les compteurs du tableau de bord. */
public record StockOverview(
        long outOfStock,
        long critical,
        long toOrder,
        long draftOrders,
        long ordersAwaitingDelivery,
        long lateDeliveries,
        long unreadNotifications) {
}
