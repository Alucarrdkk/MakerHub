package be.makerhub.notification;

import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.forecast.ForecastService;
import be.makerhub.forecast.ForecastStatus;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.order.PurchaseOrderService;
import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Vérification des situations qui évoluent avec le TEMPS, sans qu'aucune action ne les déclenche :
 * ruptures prévues et livraisons en retard (le seuil franchi, lui, est détecté au moment de la sortie).
 *
 * Appelée par la tâche planifiée quotidienne et au démarrage (NotificationScheduler), ainsi qu'à la demande
 * (POST /api/notifications/check). Elle réutilise les calculs existants (prévisions, retard des bons) :
 * aucune règle n'est recalculée ici, ce service ne fait que choisir les cas qui méritent une alerte.
 *
 * Service séparé de NotificationService pour garder un graphe de dépendances sans cycle :
 * stock → notification, et vérification → (prévision, bons, notification).
 */
@Service
public class NotificationCheckService {

    private static final Logger log = LoggerFactory.getLogger(NotificationCheckService.class);

    /**
     * Statuts qui déclenchent une alerte : la rupture est déjà là, ou elle arrivera avant la livraison
     * la plus rapide possible. TO_ORDER n'en fait pas partie : il est déjà signalé par le tableau de bord
     * et les propositions de commande, une alerte par produit à commander serait trop bavarde.
     */
    static final Set<ForecastStatus> ALERT_STATUSES = Set.of(ForecastStatus.OUT_OF_STOCK, ForecastStatus.CRITICAL);

    /**
     * Clé du verrou PostgreSQL (pg_advisory_xact_lock) qui sérialise les vérifications. Sans lui, deux vérifications
     * simultanées (deux clics sur « Vérifier maintenant », ou la tâche de 7 h pendant un clic) liraient toutes deux
     * « aucune notification non lue » et créeraient chacune la leur. Avec lui, la seconde attend la fin de la
     * première, puis voit ses notifications et n'ajoute rien en double. Valeur arbitraire, mais propre à cet
     * usage : elle ne doit servir à aucun autre verrou (celui des propositions de commande vaut 5 001).
     */
    static final long CHECK_LOCK_KEY = 7_001L;

    private final ForecastService forecastService;
    private final PurchaseOrderService purchaseOrderService;
    private final NotificationService notificationService;
    private final NotificationRepository notificationRepository;

    public NotificationCheckService(ForecastService forecastService, PurchaseOrderService purchaseOrderService,
                                    NotificationService notificationService,
                                    NotificationRepository notificationRepository) {
        this.forecastService = forecastService;
        this.purchaseOrderService = purchaseOrderService;
        this.notificationService = notificationService;
        this.notificationRepository = notificationRepository;
    }

    /**
     * Crée les notifications de rupture prévue et de livraison en retard qui manquent, en une transaction.
     * Relancer la vérification ne crée pas de doublon tant que les notifications précédentes ne sont pas lues.
     *
     * @return nombre de notifications créées
     */
    @Transactional
    public int checkNow() {
        // EN PREMIER : la recherche des notifications non lues, faite ensuite, inclut donc celles
        // d'une vérification concurrente terminée entre-temps
        notificationRepository.acquireTransactionLock(CHECK_LOCK_KEY);
        int created = checkStockouts() + checkLateDeliveries();
        log.info("Vérification des notifications : {} notification(s) créée(s)", created);
        return created;
    }

    private int checkStockouts() {
        int created = 0;
        for (ProductForecast productForecast : forecastService.calculateAll()) {
            if (ALERT_STATUSES.contains(productForecast.forecast().status())
                    && notificationService.notifyStockoutForecast(productForecast)) {
                created++;
            }
        }
        return created;
    }

    private int checkLateDeliveries() {
        int created = 0;
        for (PurchaseOrderSummary order : purchaseOrderService.findAwaitingDelivery()) {
            if (order.late() && notificationService.notifyLateDelivery(order)) {
                created++;
            }
        }
        return created;
    }
}
