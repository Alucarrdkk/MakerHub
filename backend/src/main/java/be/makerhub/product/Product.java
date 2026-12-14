package be.makerhub.product;

import java.math.BigDecimal;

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

import be.makerhub.supplier.Supplier;

/**
 * Produit du catalogue de l'atelier, correspondant à la table {@code products} (migration V2).
 *
 * Le stock actuel n'a volontairement pas de setter : selon les règles métier, il ne change
 * que par un mouvement de stock (StockMovementService). Un nouveau produit démarre donc toujours à 0.
 */
@Entity
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Unicité (insensible à la casse) garantie par l'index uq_products_sku de la migration V2
    @Column(nullable = false, length = 30)
    private String sku;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false, length = 20)
    private String unit;

    // updatable = false : Hibernate n'écrit jamais cette colonne lors d'une modification du produit.
    // Sinon, un PUT réécrirait le stock lu en début de transaction et pourrait écraser un mouvement
    // de stock enregistré entre-temps. Le stock n'est modifié que par la requête atomique
    // ProductRepository.addToStock, appelée par StockMovementService.
    @Column(name = "current_stock", nullable = false, updatable = false)
    private int currentStock;

    @Column(name = "min_threshold", nullable = false)
    private int minThreshold;

    // Conditionnement : les quantités commandées seront arrondies à un multiple de cette valeur
    @Column(name = "pack_size", nullable = false)
    private int packSize;

    // BigDecimal : un prix ne doit jamais subir les erreurs d'arrondi d'un double
    @Column(name = "unit_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;

    // Taux de TVA du produit, stocké en pourcentage entier (21) ; recopié dans chaque ligne de bon à sa création
    @Convert(converter = VatRateConverter.class)
    @Column(name = "vat_rate", nullable = false)
    private VatRate vatRate;

    // Délai de livraison du produit, en jours (V13) : seule valeur utilisée par les prévisions et les bons.
    // Le délai du fournisseur n'est qu'un « délai habituel » proposé à la création d'un produit.
    @Column(name = "lead_time_days", nullable = false)
    private int leadTimeDays;

    // LAZY : le fournisseur n'est chargé que si on en a besoin ; la liste le charge en une seule
    // requête grâce à @EntityGraph dans ProductRepository (évite le problème N+1)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "supplier_id", nullable = false)
    private Supplier supplier;

    /** Constructeur vide exigé par JPA. */
    protected Product() {
    }

    public Product(String sku, String name, String unit, int minThreshold, int packSize,
                   BigDecimal unitPrice, VatRate vatRate, int leadTimeDays, Supplier supplier) {
        this.sku = sku;
        this.name = name;
        this.unit = unit;
        this.currentStock = 0;
        this.minThreshold = minThreshold;
        this.packSize = packSize;
        this.unitPrice = unitPrice;
        this.vatRate = vatRate;
        this.leadTimeDays = leadTimeDays;
        this.supplier = supplier;
    }

    /** Produit à réapprovisionner : stock arrivé au seuil minimum ou en dessous. */
    public boolean isBelowThreshold() {
        return currentStock <= minThreshold;
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public int getCurrentStock() {
        return currentStock;
    }

    public int getMinThreshold() {
        return minThreshold;
    }

    public void setMinThreshold(int minThreshold) {
        this.minThreshold = minThreshold;
    }

    public int getPackSize() {
        return packSize;
    }

    public void setPackSize(int packSize) {
        this.packSize = packSize;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }

    public VatRate getVatRate() {
        return vatRate;
    }

    public void setVatRate(VatRate vatRate) {
        this.vatRate = vatRate;
    }

    public int getLeadTimeDays() {
        return leadTimeDays;
    }

    public void setLeadTimeDays(int leadTimeDays) {
        this.leadTimeDays = leadTimeDays;
    }

    public Supplier getSupplier() {
        return supplier;
    }

    public void setSupplier(Supplier supplier) {
        this.supplier = supplier;
    }
}
