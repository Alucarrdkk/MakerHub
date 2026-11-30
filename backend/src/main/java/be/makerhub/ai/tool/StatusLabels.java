package be.makerhub.ai.tool;

import be.makerhub.forecast.ForecastStatus;
import be.makerhub.order.PurchaseOrderStatus;

/**
 * Libellés français des statuts, tels que le modèle les lit dans les résultats des outils et le rapport :
 * il n'a rien à traduire (moins de jetons, moins d'erreurs) et reprend les mots affichés par l'application.
 */
public final class StatusLabels {

    private StatusLabels() {
    }

    public static String of(ForecastStatus status) {
        return switch (status) {
            case OUT_OF_STOCK -> "rupture";
            case CRITICAL -> "critique";
            case TO_ORDER -> "à commander";
            case OK -> "OK";
        };
    }

    /** Libellés déjà définis par l'énumération (brouillon, validé, partiellement reçu, reçu, annulé, soldé). */
    public static String of(PurchaseOrderStatus status) {
        return status.getLabel();
    }
}
