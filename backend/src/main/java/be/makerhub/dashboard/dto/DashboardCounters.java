package be.makerhub.dashboard.dto;

/**
 * Compteurs affichés en tête du tableau de bord.
 *
 * @param outOfStock             produits en rupture (prévision OUT_OF_STOCK)
 * @param critical               produits en rupture avant la livraison la plus rapide (prévision CRITICAL)
 * @param toOrder                produits à commander (prévision TO_ORDER)
 * @param draftOrders            bons de commande en brouillon
 * @param ordersAwaitingDelivery bons validés ou partiellement reçus (livraison attendue)
 * @param lateDeliveries         parmi eux, bons dont la livraison prévue est dépassée
 * @param unreadNotifications    notifications non lues
 */
public record DashboardCounters(
        long outOfStock,
        long critical,
        long toOrder,
        long draftOrders,
        long ordersAwaitingDelivery,
        long lateDeliveries,
        long unreadNotifications) {
}
