package be.makerhub.notification;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Notification affichée dans l'application, correspondant à la table {@code notifications} (migration V6).
 * Commune à tous les utilisateurs : une notification lue l'est pour toute l'équipe.
 *
 * Le produit et le bon concernés sont gardés sous forme d'identifiants, sans relation JPA : la notification
 * n'a besoin que du lien (pour que l'écran ouvre la bonne fiche), son texte étant déjà complet.
 * On évite ainsi tout chargement supplémentaire en lisant la liste. Le seul changement possible
 * après création est le passage à « lue ».
 */
@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Stocké en texte pour rester lisible en base et cohérent avec le CHECK SQL
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private NotificationType type;

    @Column(nullable = false, length = 300, updatable = false)
    private String message;

    // Null pour une livraison en retard
    @Column(name = "product_id", updatable = false)
    private Long productId;

    // Null pour une alerte de stock
    @Column(name = "purchase_order_id", updatable = false)
    private Long purchaseOrderId;

    @Column(name = "is_read", nullable = false)
    private boolean read;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Constructeur vide exigé par JPA. */
    protected Notification() {
    }

    /** Notification concernant un produit (seuil atteint, rupture prévue). */
    public static Notification forProduct(NotificationType type, String message, Long productId, Instant createdAt) {
        return new Notification(type, message, productId, null, createdAt);
    }

    /** Notification concernant un bon de commande (livraison en retard). */
    public static Notification forPurchaseOrder(NotificationType type, String message, Long purchaseOrderId,
                                                Instant createdAt) {
        return new Notification(type, message, null, purchaseOrderId, createdAt);
    }

    private Notification(NotificationType type, String message, Long productId, Long purchaseOrderId,
                         Instant createdAt) {
        this.type = type;
        this.message = message;
        this.productId = productId;
        this.purchaseOrderId = purchaseOrderId;
        this.read = false;
        // Tronqué à la microseconde, la précision de PostgreSQL : la date renvoyée à la création
        // est ainsi identique à celle relue ensuite
        this.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
    }

    /** Idempotent : marquer lue une notification déjà lue ne change rien. */
    public void markAsRead() {
        this.read = true;
    }

    public Long getId() {
        return id;
    }

    public NotificationType getType() {
        return type;
    }

    public String getMessage() {
        return message;
    }

    public Long getProductId() {
        return productId;
    }

    public Long getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public boolean isRead() {
        return read;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
