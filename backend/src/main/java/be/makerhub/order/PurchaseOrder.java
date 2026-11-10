package be.makerhub.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.product.Product;
import be.makerhub.supplier.Supplier;
import be.makerhub.user.User;

/**
 * Bon de commande adressé à un fournisseur, correspondant à la table {@code purchase_orders} (migration V4).
 *
 * L'entité protège elle-même ses règles (statut, lignes) : aucun setter, chaque changement passe par
 * une méthode qui vérifie d'abord qu'il est permis. Les règles restent ainsi au même endroit, quel que soit
 * l'appelant (API, propositions automatiques, réception, assistant IA). Un refus lève une
 * BusinessRuleException (409) avec un message français.
 */
@Entity
@Table(name = "purchase_orders")
public class PurchaseOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20, updatable = false)
    private String reference;

    // LAZY : la liste et le détail chargent le fournisseur dans la même requête (@EntityGraph)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "supplier_id", nullable = false, updatable = false)
    private Supplier supplier;

    // Stocké en texte pour rester lisible en base et cohérent avec le CHECK SQL
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PurchaseOrderStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // Facultatif en base : devient null si le compte de l'auteur est supprimé (ON DELETE SET NULL)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", updatable = false)
    private User createdBy;

    @Column(name = "validated_at")
    private Instant validatedAt;

    @Column(name = "expected_delivery_date")
    private LocalDate expectedDeliveryDate;

    // Les lignes appartiennent au bon : enregistrées avec lui (cascade), et une ligne retirée
    // de la liste est supprimée en base (orphanRemoval)
    @OneToMany(mappedBy = "purchaseOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PurchaseOrderLine> lines = new ArrayList<>();

    /** Constructeur vide exigé par JPA. */
    protected PurchaseOrder() {
    }

    /** Nouveau bon, toujours en brouillon et sans ligne. */
    public PurchaseOrder(String reference, Supplier supplier, User createdBy, Instant createdAt) {
        this.reference = reference;
        this.supplier = supplier;
        this.createdBy = createdBy;
        // Tronqué à la microseconde, la précision de PostgreSQL : la date renvoyée à la création
        // est ainsi identique à celle relue ensuite
        this.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        this.status = PurchaseOrderStatus.DRAFT;
    }

    /**
     * Ajoute un produit au brouillon, au prix actuel du catalogue.
     * Refusé si le bon n'est plus un brouillon, si le produit n'est pas fourni par le fournisseur du bon
     * (un bon ne s'adresse qu'à un fournisseur), ou s'il figure déjà dans le bon (on modifie alors sa ligne).
     *
     * @param justification explication d'une proposition automatique, null pour une saisie manuelle
     */
    public PurchaseOrderLine addLine(Product product, int quantity, String justification) {
        requireDraft();
        requireSuppliedByOrderSupplier(product);
        if (containsProduct(product.getId())) {
            throw new BusinessRuleException("Le produit « " + product.getName()
                    + " » figure déjà dans ce bon : modifiez la quantité de sa ligne");
        }
        PurchaseOrderLine line = new PurchaseOrderLine(this, product, quantity, justification);
        lines.add(line);
        return line;
    }

    public void changeLineQuantity(Long lineId, int quantity) {
        requireDraft();
        getLine(lineId).changeQuantity(quantity);
    }

    public void removeLine(Long lineId) {
        requireDraft();
        lines.remove(getLine(lineId));
    }

    /**
     * DRAFT → VALIDATED : le bon est figé et peut être envoyé. Refusé pour un bon vide, ou si l'un de ses
     * produits n'est plus fourni par le fournisseur du bon.
     */
    public void validate(Instant validatedAt, LocalDate expectedDeliveryDate) {
        requireStatus(PurchaseOrderStatus.DRAFT, "seul un brouillon peut être validé");
        if (lines.isEmpty()) {
            throw new BusinessRuleException("Le bon " + reference + " ne contient aucune ligne : il ne peut pas être validé");
        }
        // Un produit a pu changer de fournisseur depuis son ajout : le bon ne doit pas partir avec lui
        lines.forEach(line -> requireSuppliedByOrderSupplier(line.getProduct()));
        this.status = PurchaseOrderStatus.VALIDATED;
        this.validatedAt = validatedAt.truncatedTo(ChronoUnit.MICROS);
        this.expectedDeliveryDate = expectedDeliveryDate;
    }

    /**
     * VALIDATED → CANCELLED uniquement : rien n'a encore été reçu. Un brouillon ne s'annule pas,
     * il se supprime ; un bon déjà (partiellement) livré ne peut plus être annulé.
     */
    public void cancel() {
        requireStatus(PurchaseOrderStatus.VALIDATED,
                "seul un bon validé, dont rien n'a encore été reçu, peut être annulé (un brouillon se supprime)");
        this.status = PurchaseOrderStatus.CANCELLED;
    }

    /**
     * Enregistre une livraison : pour chaque ligne indiquée (id → quantité reçue maintenant), la quantité
     * reçue augmente. Une ligne absente n'a rien reçu. Le bon devient RECEIVED si tout est arrivé,
     * PARTIALLY_RECEIVED sinon.
     *
     * Toutes les lignes sont vérifiées AVANT la première modification : une réception refusée (statut,
     * ligne inconnue, quantité au-delà du reste) ne laisse aucune ligne à moitié mise à jour.
     * Le stock, lui, est mis à jour par l'appelant (ReceptionService) via les mouvements de stock.
     *
     * @param quantitiesByLineId quantité reçue maintenant pour chaque ligne livrée (une Map : une ligne au plus une fois)
     */
    public void receive(Map<Long, Integer> quantitiesByLineId) {
        requireAwaitingDelivery("seul un bon validé ou partiellement reçu peut être réceptionné");
        if (quantitiesByLineId.isEmpty()) {
            throw new BusinessRuleException("Aucune quantité reçue : indiquez au moins une ligne livrée");
        }
        quantitiesByLineId.forEach((lineId, quantity) -> getLine(lineId).requireReceivable(quantity));

        quantitiesByLineId.forEach((lineId, quantity) -> getLine(lineId).receive(quantity));
        this.status = isFullyReceived() ? PurchaseOrderStatus.RECEIVED : PurchaseOrderStatus.PARTIALLY_RECEIVED;
    }

    /**
     * PARTIALLY_RECEIVED → CLOSED : le reste ne sera jamais livré. Le reliquat cesse alors de compter
     * comme « déjà en commande » et le bon n'est plus jamais en retard. Un bon validé dont rien n'est
     * arrivé s'annule (cancel) ; un bon entièrement reçu est déjà terminé.
     */
    public void close() {
        requireStatus(PurchaseOrderStatus.PARTIALLY_RECEIVED,
                "seul un bon partiellement reçu peut être soldé (un bon validé dont rien n'est arrivé s'annule)");
        this.status = PurchaseOrderStatus.CLOSED;
    }

    /** Toutes les lignes ont été entièrement livrées. */
    public boolean isFullyReceived() {
        return lines.stream().allMatch(PurchaseOrderLine::isFullyReceived);
    }

    /** Vérifie que le bon est encore un brouillon, seul état où il peut être modifié ou supprimé. */
    public void requireDraft() {
        requireStatus(PurchaseOrderStatus.DRAFT, "seul un brouillon peut être modifié ou supprimé");
    }

    /**
     * Vérifie que le bon peut être exporté en PDF : seulement s'il a été validé et n'est pas annulé.
     * Un brouillon peut encore changer, et un bon annulé ne doit pas être envoyé par erreur au fournisseur.
     */
    public void requireExportable() {
        if (!status.isExportable()) {
            throw new BusinessRuleException("Le bon " + reference + " a le statut « " + status.getLabel()
                    + " » : seul un bon validé, partiellement reçu, reçu ou soldé peut être exporté en PDF");
        }
    }

    public boolean containsProduct(Long productId) {
        return lines.stream().anyMatch(line -> line.getProduct().getId().equals(productId));
    }

    /** En retard : marchandise attendue dont la date de livraison prévue est dépassée. */
    public boolean isLate(LocalDate today) {
        return status.isAwaitingDelivery()
                && expectedDeliveryDate != null
                && expectedDeliveryDate.isBefore(today);
    }

    /** Montant total du bon (somme des lignes), toujours avec 2 décimales, 0,00 pour un bon vide. */
    public BigDecimal getTotalAmount() {
        return lines.stream()
                .map(PurchaseOrderLine::getLineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2);
    }

    /** Un bon ne s'adresse qu'à un fournisseur : chacun de ses produits doit être fourni par lui. */
    private void requireSuppliedByOrderSupplier(Product product) {
        if (!Objects.equals(product.getSupplier().getId(), supplier.getId())) {
            throw new BusinessRuleException("Le produit « " + product.getName() + " » n'est pas fourni par "
                    + supplier.getName() + " : il ne peut pas figurer dans ce bon");
        }
    }

    /** Ligne de CE bon ; 404 si l'id est inconnu ou désigne la ligne d'un autre bon. */
    PurchaseOrderLine getLine(Long lineId) {
        return lines.stream()
                // Dans ce sens : une ligne tout juste ajoutée n'a pas encore d'id (attribué à l'enregistrement)
                .filter(line -> lineId.equals(line.getId()))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Ligne introuvable (id " + lineId + ") dans le bon " + reference));
    }

    private void requireStatus(PurchaseOrderStatus expected, String rule) {
        if (status != expected) {
            throw statusRefused(rule);
        }
    }

    private void requireAwaitingDelivery(String rule) {
        if (!status.isAwaitingDelivery()) {
            throw statusRefused(rule);
        }
    }

    private BusinessRuleException statusRefused(String rule) {
        return new BusinessRuleException("Le bon " + reference + " a le statut « " + status.getLabel() + " » : " + rule);
    }

    public Long getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public Supplier getSupplier() {
        return supplier;
    }

    public PurchaseOrderStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public User getCreatedBy() {
        return createdBy;
    }

    public Instant getValidatedAt() {
        return validatedAt;
    }

    public LocalDate getExpectedDeliveryDate() {
        return expectedDeliveryDate;
    }

    /** Lignes en lecture seule : on les modifie uniquement par les méthodes du bon, qui vérifient les règles. */
    public List<PurchaseOrderLine> getLines() {
        return List.copyOf(lines);
    }
}
