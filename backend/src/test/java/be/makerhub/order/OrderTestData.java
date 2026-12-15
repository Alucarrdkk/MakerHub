package be.makerhub.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.springframework.test.util.ReflectionTestUtils;

import be.makerhub.product.Product;
import be.makerhub.product.VatRate;
import be.makerhub.supplier.Supplier;
import be.makerhub.user.Role;
import be.makerhub.user.User;

/**
 * Entités prêtes à l'emploi pour les tests unitaires des bons de commande.
 * Les id sont normalement attribués par la base : les tests les écrivent directement (ReflectionTestUtils)
 * pour simuler des entités relues en base.
 */
final class OrderTestData {

    static final Instant NOW = Instant.parse("2026-11-10T10:00:00Z");
    /** Fuseau des horloges des tests unitaires (Clock.fixed(NOW, ZoneOffset.UTC)). */
    static final ZoneId ZONE = ZoneOffset.UTC;
    static final User AUTHOR = new User("magasinier", "hash", "Marc Magasinier", Role.MAGASINIER);
    static final User RESPONSIBLE = new User("responsable", "hash", "Rita Responsable", Role.RESPONSABLE);
    /** Seuil d'approbation d'origine des paramètres de gestion (migration V9), comme dans la base de test. */
    static final BigDecimal APPROVAL_THRESHOLD = new BigDecimal("500.00");

    private OrderTestData() {
    }

    static Supplier supplier(Long id, String name, int leadTimeDays) {
        Supplier supplier = new Supplier(name, null, null, leadTimeDays);
        ReflectionTestUtils.setField(supplier, "id", id);
        return supplier;
    }

    /** Produit dont le délai est le délai habituel de son fournisseur, comme dans les données de démonstration. */
    static Product product(Long id, String name, Supplier supplier, int stock, int minThreshold, int packSize,
                           String unitPrice) {
        return product(id, name, supplier, stock, minThreshold, packSize, unitPrice, supplier.getLeadTimeDays());
    }

    static Product product(Long id, String name, Supplier supplier, int stock, int minThreshold, int packSize,
                           String unitPrice, int leadTimeDays) {
        Product product = new Product("SKU-" + id, name, "pièce", minThreshold, packSize, new BigDecimal(unitPrice),
                VatRate.STANDARD, leadTimeDays, supplier);
        ReflectionTestUtils.setField(product, "id", id);
        ReflectionTestUtils.setField(product, "currentStock", stock);
        return product;
    }

    static PurchaseOrder draft(Long id, Supplier supplier) {
        PurchaseOrder order = new PurchaseOrder("BC-2026-" + String.format("%04d", id), supplier, AUTHOR, NOW);
        ReflectionTestUtils.setField(order, "id", id);
        return order;
    }

    /** Ajoute une ligne au brouillon et lui donne un id, comme après son enregistrement. */
    static PurchaseOrderLine addLine(PurchaseOrder order, Long lineId, Product product, int quantity,
                                     String justification) {
        PurchaseOrderLine line = order.addLine(product, quantity, justification);
        ReflectionTestUtils.setField(line, "id", lineId);
        return line;
    }
}
