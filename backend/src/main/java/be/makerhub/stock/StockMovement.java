package be.makerhub.stock;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import be.makerhub.product.Product;
import be.makerhub.user.User;

/**
 * Mouvement de stock (entrée ou sortie), correspondant à la table {@code stock_movements} (migration V3).
 *
 * Un mouvement est immuable : aucun setter, et toutes les colonnes sont {@code updatable = false}.
 * Pour la traçabilité, une erreur de saisie ne se modifie pas et ne se supprime pas :
 * elle se corrige par un mouvement inverse, qui reste visible dans l'historique.
 */
@Entity
@Table(name = "stock_movements")
public class StockMovement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // LAZY : la liste charge produit et auteur en une seule requête grâce à @EntityGraph (évite le N+1)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false, updatable = false)
    private Product product;

    // Stocké en texte ('IN', 'OUT') pour rester lisible en base et cohérent avec le CHECK SQL
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private MovementType type;

    @Column(nullable = false, updatable = false)
    private int quantity;

    // Stock réel du produit juste après ce mouvement (relu en base, voir StockMovementService)
    @Column(name = "stock_after", nullable = false, updatable = false)
    private int stockAfter;

    @Column(length = 200, updatable = false)
    private String reason;

    // Facultatif en base : devient null si le compte de l'auteur est supprimé (ON DELETE SET NULL)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", updatable = false)
    private User createdBy;

    // Fixée en Java plutôt que par le DEFAULT now() de la base : la réponse 201 peut ainsi la renvoyer
    // sans relire la ligne. Tronquée à la microseconde, la précision de PostgreSQL, pour que la date
    // renvoyée à la création soit identique à celle relue ensuite dans l'historique.
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Constructeur vide exigé par JPA. */
    protected StockMovement() {
    }

    public StockMovement(Product product, MovementType type, int quantity, int stockAfter,
                         String reason, User createdBy) {
        this.product = product;
        this.type = type;
        this.quantity = quantity;
        this.stockAfter = stockAfter;
        this.reason = reason;
        this.createdBy = createdBy;
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public MovementType getType() {
        return type;
    }

    public int getQuantity() {
        return quantity;
    }

    public int getStockAfter() {
        return stockAfter;
    }

    public String getReason() {
        return reason;
    }

    public User getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
