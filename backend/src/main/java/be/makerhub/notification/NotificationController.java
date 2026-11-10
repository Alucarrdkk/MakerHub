package be.makerhub.notification;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.common.PageResponse;
import be.makerhub.notification.dto.NotificationCheckResponse;
import be.makerhub.notification.dto.NotificationCountResponse;
import be.makerhub.notification.dto.NotificationResponse;

/**
 * Notifications de l'application, accessibles à tout utilisateur connecté (magasinier et responsable).
 * Elles sont communes à toute l'équipe : une notification lue l'est pour tout le monde.
 */
@Tag(name = "Notifications", description = """
        Alertes communes à tous les utilisateurs. THRESHOLD_REACHED : créée lors d'une sortie de stock qui fait \
        passer le stock d'au-dessus du seuil minimum à « au seuil ou en dessous ». STOCKOUT_FORECAST : produit \
        dont la prévision est CRITICAL ou OUT_OF_STOCK. LATE_DELIVERY : bon validé ou partiellement reçu dont \
        la livraison prévue est dépassée. Ces deux derniers types sont vérifiés chaque jour à 7 h, au démarrage \
        et à la demande (POST /check). Pas de doublon : aucune notification n'est créée s'il en existe déjà une \
        non lue du même type pour le même produit ou bon ; après lecture, elle peut être recréée (rappel).""")
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationCheckService notificationCheckService;

    public NotificationController(NotificationService notificationService,
                                  NotificationCheckService notificationCheckService) {
        this.notificationService = notificationService;
        this.notificationCheckService = notificationCheckService;
    }

    @Operation(summary = "Lister les notifications (les plus récentes d'abord), avec pagination")
    @GetMapping
    public PageResponse<NotificationResponse> search(
            @Parameter(description = "Ne garder que les notifications non lues")
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @Parameter(description = "Numéro de page, à partir de 0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Nombre de notifications par page (100 au maximum)")
            @RequestParam(defaultValue = "20") int size) {
        return notificationService.search(unreadOnly, page, size);
    }

    @Operation(summary = "Nombre de notifications non lues (badge du menu)")
    @GetMapping("/unread-count")
    public NotificationCountResponse countUnread() {
        return new NotificationCountResponse(notificationService.countUnread());
    }

    @Operation(summary = "Marquer une notification comme lue (sans effet si elle l'est déjà)")
    @PostMapping("/{id}/read")
    public NotificationResponse markAsRead(@PathVariable Long id) {
        return notificationService.markAsRead(id);
    }

    @Operation(summary = "Marquer toutes les notifications comme lues",
            description = "Renvoie le nombre de notifications qui viennent de passer à « lue ».")
    @PostMapping("/read-all")
    public NotificationCountResponse markAllAsRead() {
        return new NotificationCountResponse(notificationService.markAllAsRead());
    }

    @Operation(summary = "Vérifier maintenant les ruptures prévues et les livraisons en retard",
            description = "Même vérification que la tâche quotidienne. Renvoie le nombre de notifications créées.")
    @PostMapping("/check")
    public NotificationCheckResponse check() {
        return new NotificationCheckResponse(notificationCheckService.checkNow());
    }
}
