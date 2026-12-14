package be.makerhub.order;

import java.time.Clock;
import java.time.LocalDate;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.notification.NotificationService;
import be.makerhub.notification.NotificationType;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.settings.AppSettingsService;
import be.makerhub.user.UserService;

/**
 * Circuit de validation des bons de commande : validation directe, soumission à approbation, approbation,
 * refus et retrait de la demande (même découpage que ReceptionService pour la réception et le solde).
 *
 * Les règles (statut requis, lignes, fournisseur, seuil, rôle pour la validation) sont dans l'entité
 * PurchaseOrder ; ce service charge le bon VERROUILLÉ (getOrderForUpdate), fournit l'utilisateur, l'instant et
 * le seuil, puis gère les notifications du circuit. Le tout dans UNE transaction : si une notification échoue,
 * l'action est annulée avec elle. Le verrou garantit aussi que deux actions simultanées sur le même bon
 * (ex. approbation et retrait) s'exécutent l'une après l'autre : la seconde voit le statut laissé par la première.
 *
 * Le DTO est construit AVANT de toucher aux notifications : leurs textes en ont besoin, et c'est le bon
 * tel qu'il vient d'être modifié qui doit être renvoyé.
 */
@Service
@Transactional(readOnly = true)
public class PurchaseOrderApprovalService {

    private final PurchaseOrderService purchaseOrderService;
    private final UserService userService;
    private final NotificationService notificationService;
    // Seuil d'approbation actuel : relu à chaque action, un changement s'applique donc immédiatement
    private final AppSettingsService appSettingsService;
    private final Clock clock;

    public PurchaseOrderApprovalService(PurchaseOrderService purchaseOrderService, UserService userService,
                                        NotificationService notificationService,
                                        AppSettingsService appSettingsService, Clock clock) {
        this.purchaseOrderService = purchaseOrderService;
        this.userService = userService;
        this.notificationService = notificationService;
        this.appSettingsService = appSettingsService;
        this.clock = clock;
    }

    /**
     * Valide un brouillon : il devient le document envoyé au fournisseur, livraison attendue après le délai le plus
     * long de ses produits. Au-delà du seuil d'approbation, réservé au responsable (403 pour un magasinier, qui doit
     * soumettre le bon). Aucune notification créée : la personne a agi elle-même. Un refus précédent encore
     * non lu est marqué lu : le bon refusé a été corrigé puis validé, l'alerte « refusé » n'a plus d'objet.
     */
    @Transactional
    public PurchaseOrderDetail validate(Long orderId, String username) {
        PurchaseOrder order = purchaseOrderService.getOrderForUpdate(orderId);
        order.validate(userService.getByUsername(username), clock.instant(), expectedDeliveryDate(order),
                appSettingsService.current().approvalThreshold());
        PurchaseOrderDetail detail = purchaseOrderService.toDetail(order);
        notificationService.markOrderNotificationsAsRead(orderId, NotificationType.ORDER_REJECTED);
        return detail;
    }

    /**
     * Soumet un brouillon au-delà du seuil à l'approbation d'un responsable, qui est notifié.
     * Un refus précédent encore non lu est marqué lu : le magasinier a corrigé son bon.
     */
    @Transactional
    public PurchaseOrderDetail submit(Long orderId, String username) {
        PurchaseOrder order = purchaseOrderService.getOrderForUpdate(orderId);
        order.submitForApproval(userService.getByUsername(username), clock.instant(),
                appSettingsService.current().approvalThreshold());
        PurchaseOrderDetail detail = purchaseOrderService.toDetail(order);
        notificationService.markOrderNotificationsAsRead(orderId, NotificationType.ORDER_REJECTED);
        notificationService.notifyApprovalRequested(detail);
        return detail;
    }

    /** Approuve un bon soumis (route réservée au responsable) : il est validé, les magasiniers sont notifiés. */
    @Transactional
    public PurchaseOrderDetail approve(Long orderId, String username) {
        PurchaseOrder order = purchaseOrderService.getOrderForUpdate(orderId);
        order.approve(userService.getByUsername(username), clock.instant(), expectedDeliveryDate(order));
        PurchaseOrderDetail detail = purchaseOrderService.toDetail(order);
        notificationService.markOrderNotificationsAsRead(orderId, NotificationType.APPROVAL_REQUESTED);
        notificationService.notifyOrderApproved(detail);
        return detail;
    }

    /**
     * Refuse un bon soumis (route réservée au responsable) : il redevient un brouillon avec le motif, enregistré
     * sans les espaces de début et de fin. Les magasiniers sont notifiés.
     */
    @Transactional
    public PurchaseOrderDetail reject(Long orderId, String username, String reason) {
        PurchaseOrder order = purchaseOrderService.getOrderForUpdate(orderId);
        order.reject(userService.getByUsername(username), clock.instant(), reason == null ? null : reason.strip());
        PurchaseOrderDetail detail = purchaseOrderService.toDetail(order);
        notificationService.markOrderNotificationsAsRead(orderId, NotificationType.APPROVAL_REQUESTED);
        notificationService.notifyOrderRejected(detail);
        return detail;
    }

    /**
     * Retire une demande d'approbation avant la décision : le bon redevient un brouillon modifiable.
     * La demande n'a plus d'objet : elle est marquée lue. Aucune nouvelle notification.
     * Pas d'utilisateur en paramètre : le retrait n'enregistre aucun auteur et il est ouvert aux deux rôles.
     */
    @Transactional
    public PurchaseOrderDetail withdraw(Long orderId) {
        PurchaseOrder order = purchaseOrderService.getOrderForUpdate(orderId);
        order.withdrawSubmission();
        PurchaseOrderDetail detail = purchaseOrderService.toDetail(order);
        notificationService.markOrderNotificationsAsRead(orderId, NotificationType.APPROVAL_REQUESTED);
        return detail;
    }

    /**
     * Livraison attendue après le délai le plus long des lignes (le bon arrive en une fois), compté à partir
     * d'aujourd'hui (fuseau de l'atelier). Les contrôles de l'entité (bon non vide) passent après ce calcul :
     * un bon vide donne ici aujourd'hui + 0, puis est refusé par validate / approve.
     */
    private LocalDate expectedDeliveryDate(PurchaseOrder order) {
        return LocalDate.now(clock).plusDays(order.longestLineLeadTimeDays());
    }
}
