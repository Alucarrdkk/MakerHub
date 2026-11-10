package be.makerhub.notification;

import be.makerhub.common.FrenchFormat;
import be.makerhub.forecast.ProductForecast;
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

    private static String days(int count) {
        return count + (count > 1 ? " jours" : " jour");
    }
}
