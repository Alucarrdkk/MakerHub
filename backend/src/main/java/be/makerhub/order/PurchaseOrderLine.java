package be.makerhub.order;

import java.math.BigDecimal;
import java.util.Comparator;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.product.Product;
import be.makerhub.product.VatRate;
import be.makerhub.product.VatRateConverter;

/**
 * Ligne d'un bon de commande, correspondant à la table {@code purchase_order_lines} (migration V4).
 * Elle est toujours créée par son bon (PurchaseOrder.addLine), qui vérifie les règles d'ajout.
 */
@Entity
@Table(name = "purchase_order_lines")
public class PurchaseOrderLine {

    /** Ordre d'affichage des lignes (écran et PDF) : par désignation du produit. */
    public static final Comparator<PurchaseOrderLine> BY_PRODUCT_NAME =
            Comparator.comparing(line -> line.getProduct().getName());

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_order_id", nullable = false, updatable = false)
    private PurchaseOrder purchaseOrder;

    // LAZY : le détail d'un bon charge les produits de ses lignes en une seule requête (@EntityGraph)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false, updatable = false)
    private Product product;

    @Column(name = "quantity_ordered", nullable = false)
    private int quantityOrdered;

    // Cumul des quantités livrées, augmenté à chaque réception ; jamais plus que la quantité commandée
    @Column(name = "quantity_received", nullable = false)
    private int quantityReceived;

    // Prix figé à l'ajout de la ligne : le bon garde le prix convenu même si le catalogue change
    @Column(name = "unit_price", nullable = false, precision = 10, scale = 2, updatable = false)
    private BigDecimal unitPrice;

    // Taux de TVA figé à l'ajout de la ligne, pour la même raison que le prix : changer le taux du produit
    // ensuite ne modifie pas un bon déjà établi
    @Convert(converter = VatRateConverter.class)
    @Column(name = "vat_rate", nullable = false, updatable = false)
    private VatRate vatRate;

    // Explication de la quantité proposée automatiquement ; null pour une ligne saisie à la main
    @Column(length = 500, updatable = false)
    private String justification;

    /** Constructeur vide exigé par JPA. */
    protected PurchaseOrderLine() {
    }

    PurchaseOrderLine(PurchaseOrder purchaseOrder, Product product, int quantityOrdered, String justification) {
        this.purchaseOrder = purchaseOrder;
        this.product = product;
        this.quantityOrdered = quantityOrdered;
        this.quantityReceived = 0;
        this.unitPrice = product.getUnitPrice();
        this.vatRate = product.getVatRate();
        this.justification = justification;
    }

    /** Montant de la ligne : prix unitaire × quantité commandée (2 décimales, comme le prix). */
    public BigDecimal getLineTotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantityOrdered));
    }

    /**
     * Nouvelle quantité, décidée par le magasinier. La justification d'origine est conservée :
     * elle explique toujours le calcul proposé, que le magasinier a choisi d'ajuster.
     */
    void changeQuantity(int quantity) {
        this.quantityOrdered = quantity;
    }

    /** Quantité encore attendue du fournisseur : commandé − déjà reçu. */
    public int getRemainingQuantity() {
        return quantityOrdered - quantityReceived;
    }

    public boolean isFullyReceived() {
        return getRemainingQuantity() == 0;
    }

    /**
     * Vérifie qu'une quantité peut être réceptionnée sur cette ligne, sans rien modifier.
     * On ne reçoit jamais plus que le reste attendu : un surplus livré par le fournisseur ne fait pas
     * partie de la commande, il s'enregistre à part par un mouvement de stock manuel (entrée).
     */
    void requireReceivable(int quantity) {
        if (quantity < 1) {
            throw new BusinessRuleException("Produit « " + product.getName() + " » : la quantité reçue doit être d'au moins 1");
        }
        if (quantity > getRemainingQuantity()) {
            throw new BusinessRuleException("Produit « " + product.getName() + " » : impossible de réceptionner "
                    + quantity + ", il reste " + getRemainingQuantity() + " à recevoir");
        }
    }

    /** Ajoute une quantité livrée ; appelée par PurchaseOrder.receive, après requireReceivable. */
    void receive(int quantity) {
        this.quantityReceived += quantity;
    }

    public Long getId() {
        return id;
    }

    public PurchaseOrder getPurchaseOrder() {
        return purchaseOrder;
    }

    public Product getProduct() {
        return product;
    }

    public int getQuantityOrdered() {
        return quantityOrdered;
    }

    public int getQuantityReceived() {
        return quantityReceived;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public VatRate getVatRate() {
        return vatRate;
    }

    public String getJustification() {
        return justification;
    }
}
