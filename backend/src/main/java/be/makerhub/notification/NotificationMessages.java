package be.makerhub.notification;

import be.makerhub.common.FrenchFormat;
import be.makerhub.forecast.ProductForecast;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.product.Product;

/**
 * Textes des notifications, construits à UN SEUL endroit : le ton et le format (dates françaises,
 * guillemets « ») restent identiques pour tous les types, et un changement de formulation ne touche
 * qu'à ce fichier. Le texte est figé à la création : il décrit la situation au moment de l'alerte.
 * Longueur maximale en base : 300 caractères (nom de produit : 150 au plus, fournisseur : 100 au plus).
 */
public final class NotificationMessages {

    private NotificationMessages() {
    }

    /**
     * Ex. « Seuil minimum atteint pour « Filament PLA blanc 1,75 mm (1 kg) » : stock 5 bobine (seuil 5). »
     * Tournure « stock N unité » : l'unité est un libellé saisi librement, elle ne s'accorde pas au pluriel.
     */
    public static String thresholdReached(Product product) {
        return "Seuil minimum atteint pour « %s » : stock %d %s (seuil %d).".formatted(
                product.getName(), product.getCurrentStock(), product.getUnit(), product.getMinThreshold());
    }

    /**
     * Rupture prévue (statut CRITICAL) ou stock déjà nul (OUT_OF_STOCK). Le délai du fournisseur est rappelé :
     * c'est lui qui explique l'urgence (la commande arrivera au plus tôt dans ce délai).
     */
    public static String stockoutForecast(ProductForecast productForecast) {
        Product product = productForecast.product();
        String leadTime = days(product.getSupplier().getLeadTimeDays());
        if (product.getCurrentStock() == 0) {
            return "« %s » est en rupture de stock (délai du fournisseur : %s).".formatted(product.getName(), leadTime);
        }
        return "Rupture prévue le %s pour « %s », avant la livraison la plus rapide possible (délai du fournisseur : %s)."
                .formatted(FrenchFormat.date(productForecast.forecast().estimatedStockoutDate()),
                        product.getName(), leadTime);
    }

    /** Ex. « Livraison en retard : le bon BC-2026-0001 de ElectroComposants était attendu le 08/11/2026. » */
    public static String lateDelivery(PurchaseOrderSummary order) {
        return "Livraison en retard : le bon %s de %s était attendu le %s.".formatted(
                order.reference(), order.supplierName(), FrenchFormat.date(order.expectedDeliveryDate()));
    }

    /**
     * Ex. « Bon BC-2026-0412 de Matériaux Laser Wallonie à approuver (569,00 €), soumis par Marc Magasinier. »
     * Longueur bornée : référence 20, fournisseur 100, nom 100, montant 15 au plus → moins de 300 caractères.
     * Attention : le seed (R__demo_data.sql) recopie ce format pour son bon de démo « à approuver ».
     */
    public static String approvalRequested(PurchaseOrderDetail order) {
        return "Bon %s de %s à approuver (%s), soumis par %s.".formatted(order.reference(), order.supplierName(),
                FrenchFormat.amount(order.totalAmount()), nameOrDefault(order.submittedByName()));
    }

    /** Ex. « Bon BC-2026-0412 de Matériaux Laser Wallonie approuvé par Rita Responsable : il peut être envoyé au fournisseur. » */
    public static String orderApproved(PurchaseOrderDetail order) {
        return "Bon %s de %s approuvé par %s : il peut être envoyé au fournisseur.".formatted(
                order.reference(), order.supplierName(), nameOrDefault(order.validatedByName()));
    }

    /**
     * Ex. « Bon BC-2026-0412 de Matériaux Laser Wallonie refusé par Rita Responsable : motif à consulter dans le bon. »
     * Le motif n'est pas recopié : sa longueur ferait dépasser la colonne, et le bon reste la seule source de vérité.
     */
    public static String orderRejected(PurchaseOrderDetail order) {
        return "Bon %s de %s refusé par %s : motif à consulter dans le bon.".formatted(
                order.reference(), order.supplierName(), nameOrDefault(order.rejectedByName()));
    }

    /** Nom inconnu (compte supprimé depuis) : la phrase reste correcte. */
    private static String nameOrDefault(String fullName) {
        return fullName == null ? "un utilisateur" : fullName;
    }

    private static String days(int count) {
        return count + (count > 1 ? " jours" : " jour");
    }
}
