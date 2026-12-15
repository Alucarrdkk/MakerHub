package be.makerhub.notification;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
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
import be.makerhub.security.SecurityRoles;

/**
 * Notifications de l'application, accessibles à tout utilisateur connecté (magasinier et responsable).
 * Chacun ne voit que les notifications communes et celles destinées à son rôle : le rôle connecté est
 * transmis au service (lu dans le jeton déjà vérifié, voir SecurityRoles). Une notification lue l'est pour
 * tous ceux qui la voient.
 */
@Tag(name = "Notifications", description = """
        Alertes communes à tous, ou ciblées par rôle (circuit d'approbation). THRESHOLD_REACHED : créée lors d'une sortie de stock qui fait \
        passer le stock d'au-dessus du seuil minimum à « au seuil ou en dessous ». STOCKOUT_FORECAST : produit \
        dont la prévision est CRITICAL ou OUT_OF_STOCK. LATE_DELIVERY : bon validé ou partiellement reçu dont \
        la livraison prévue est dépassée. Ces deux derniers types sont vérifiés chaque jour à 7 h, au démarrage \
        et à la demande (POST /check). Pas de doublon : aucune notification n'est créée s'il en existe déjà une \
        non lue du même type pour le même produit ou bon ; après lecture, elle peut être recréée (rappel). \
        Circuit d'approbation des bons, notifications ciblées par rôle : APPROVAL_REQUESTED (bon soumis, pour les \
        responsables), ORDER_APPROVED et ORDER_REJECTED (décision, pour les magasiniers) ; elles sont marquées lues \
        automatiquement quand l'action qu'elles demandent est faite. Liste, compteur et « tout marquer comme lu » \
        ne portent que sur les notifications visibles par le rôle connecté ; marquer une notification non visible \
        renvoie 404.""")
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
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserDetails currentUser) {
        return notificationService.search(SecurityRoles.roleOf(currentUser), unreadOnly, page, size);
    }

    @Operation(summary = "Nombre de notifications non lues (badge du menu)")
    @GetMapping("/unread-count")
    public NotificationCountResponse countUnread(@AuthenticationPrincipal UserDetails currentUser) {
        return new NotificationCountResponse(notificationService.countUnread(SecurityRoles.roleOf(currentUser)));
    }

    @Operation(summary = "Marquer une notification comme lue (sans effet si elle l'est déjà)",
            description = "404 si la notification n'existe pas ou n'est pas visible par le rôle connecté.")
    @PostMapping("/{id}/read")
    public NotificationResponse markAsRead(@PathVariable Long id, @AuthenticationPrincipal UserDetails currentUser) {
        return notificationService.markAsRead(id, SecurityRoles.roleOf(currentUser));
    }

    @Operation(summary = "Marquer toutes les notifications visibles par le rôle connecté comme lues",
            description = "Renvoie le nombre de notifications qui viennent de passer à « lue ». Les notifications "
                    + "destinées à l'autre rôle ne sont pas touchées.")
    @PostMapping("/read-all")
    public NotificationCountResponse markAllAsRead(@AuthenticationPrincipal UserDetails currentUser) {
        return new NotificationCountResponse(notificationService.markAllAsRead(SecurityRoles.roleOf(currentUser)));
    }

    @Operation(summary = "Vérifier maintenant les ruptures prévues et les livraisons en retard",
            description = "Même vérification que la tâche quotidienne. Renvoie le nombre de notifications créées.")
    @PostMapping("/check")
    public NotificationCheckResponse check() {
        return new NotificationCheckResponse(notificationCheckService.checkNow());
    }
}
