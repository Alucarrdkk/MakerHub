package be.makerhub.dashboard;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.dashboard.dto.DashboardCounters;
import be.makerhub.dashboard.dto.DashboardResponse;
import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.notification.NotificationService;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.user.Role;

/**
 * Tableau de bord : ASSEMBLE des données déjà calculées par les autres services (prévisions, bons de commande,
 * notifications). Aucune règle métier nouvelle ici : les chiffres sont donc toujours identiques à ceux
 * des pages Prévisions et Bons de commande.
 *
 * Une transaction en lecture pour tout le tableau : elle permet de lire les données liées (fournisseurs,
 * lignes des bons) pendant l'assemblage. Elle ne fige pas la base : en READ COMMITTED (réglage par défaut
 * de PostgreSQL), chaque requête voit les dernières données validées, donc un mouvement enregistré entre
 * deux requêtes peut créer un léger décalage entre deux chiffres. Sans conséquence pour un tableau de bord,
 * qui est relu à chaque affichage.
 */
@Service
@Transactional(readOnly = true)
public class DashboardService {

    /** Nombre maximal de produits urgents affichés : le tableau de bord résume, la page Prévisions détaille. */
    static final int MAX_CRITICAL_PRODUCTS = 10;

    private final ForecastService forecastService;
    private final PurchaseOrderService purchaseOrderService;
    private final NotificationService notificationService;

    public DashboardService(ForecastService forecastService, PurchaseOrderService purchaseOrderService,
                            NotificationService notificationService) {
        this.forecastService = forecastService;
        this.purchaseOrderService = purchaseOrderService;
        this.notificationService = notificationService;
    }

    /** @param role rôle de l'utilisateur connecté : seul le nombre de notifications non lues en dépend */
    public DashboardResponse getDashboard(Role role) {
        // Déjà triées par urgence (statut, puis rupture la plus proche, puis nom)
        List<ForecastResponse> forecasts = forecastService.findAll();
        // Déjà triés par livraison prévue croissante : les retards, les plus anciens d'abord, sont en tête
        List<PurchaseOrderSummary> ordersInProgress = purchaseOrderService.findAwaitingDelivery();
        List<PurchaseOrderSummary> lateDeliveries = ordersInProgress.stream()
                .filter(PurchaseOrderSummary::late)
                .toList();

        Map<ForecastStatus, Long> productsByStatus = forecasts.stream()
                .collect(Collectors.groupingBy(ForecastResponse::status, Collectors.counting()));
        DashboardCounters counters = new DashboardCounters(
                productsByStatus.getOrDefault(ForecastStatus.OUT_OF_STOCK, 0L),
                productsByStatus.getOrDefault(ForecastStatus.CRITICAL, 0L),
                productsByStatus.getOrDefault(ForecastStatus.TO_ORDER, 0L),
                purchaseOrderService.countDrafts(),
                purchaseOrderService.countPendingApproval(),
                ordersInProgress.size(),
                lateDeliveries.size(),
                notificationService.countUnread(role));

        List<ForecastResponse> criticalProducts = forecasts.stream()
                .filter(forecast -> forecast.status() != ForecastStatus.OK)
                .limit(MAX_CRITICAL_PRODUCTS)
                .toList();

        return new DashboardResponse(counters, criticalProducts, ordersInProgress, lateDeliveries);
    }
}
