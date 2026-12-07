package be.makerhub.order;

import static be.makerhub.common.FrenchFormat.decimal;

import java.math.RoundingMode;

import be.makerhub.forecast.Forecast;
import be.makerhub.forecast.ForecastCalculator;
import be.makerhub.product.Product;

/**
 * Texte qui explique, en français et chiffres à l'appui, la quantité d'une ligne proposée automatiquement.
 * Il est enregistré avec la ligne : le magasinier comprend la proposition, et l'assistant IA pourra
 * la réexpliquer plus tard. C'est le SEUL endroit où ce texte est construit. La couverture citée est celle du
 * calcul (paramètre en vigueur au moment de la proposition) : le texte reste juste si le paramètre change ensuite.
 *
 * Exemple : « Consommation moyenne 0,47/jour × (délai 10 j + couverture 14 j) = 11,2 ; + seuil minimum 10 ;
 * − stock 4 ; − déjà en commande 10 ; besoin 7,2 → 10 (conditionnement de 5). »
 */
public final class ProposalJustification {

    private ProposalJustification() {
    }

    /**
     * @param product         produit proposé (stock, seuil, conditionnement, délai de son fournisseur)
     * @param forecast        prévision brute du produit (consommations exactes, situation inhabituelle)
     * @param quantityOnOrder quantité déjà commandée et pas encore livrée
     * @param result          calcul de la quantité proposée
     */
    public static String build(Product product, Forecast forecast, long quantityOnOrder, OrderQuantity result) {
        String calculation = "Consommation moyenne " + decimal(forecast.averageDailyConsumption(), 2) + "/jour"
                + " × (délai " + product.getSupplier().getLeadTimeDays() + " j"
                + " + couverture " + result.coverageDays() + " j)"
                + " = " + decimal(result.coverageNeed(), 1)
                + " ; + seuil minimum " + product.getMinThreshold()
                + " ; − stock " + product.getCurrentStock()
                + " ; − déjà en commande " + quantityOnOrder
                + " ; besoin " + displayedNeed(result.need()) + " → " + result.quantity()
                + " (conditionnement de " + product.getPackSize() + ").";
        return forecast.unusualConsumption() ? calculation + " " + unusualConsumptionWarning(forecast) : calculation;
    }

    /**
     * Besoin arrondi au dixième SUPÉRIEUR : un besoin positif, même minuscule (0,01), s'affiche « 0,1 » et
     * jamais « 0 », ce qui contredirait la règle « besoin <= 0 → pas de proposition ».
     * Un besoin exact (7,2) reste inchangé, car l'arrondi part de la valeur nettoyée par le calculateur.
     */
    private static String displayedNeed(double need) {
        return decimal(OrderQuantityCalculator.cleanNeed(need).setScale(1, RoundingMode.CEILING).doubleValue(), 1);
    }

    /** Signale une hausse récente : la moyenne sur 30 jours sous-estime peut-être le besoin réel. */
    private static String unusualConsumptionWarning(Forecast forecast) {
        return "Attention : consommation en hausse, " + decimal(forecast.recentDailyConsumption(), 2)
                + "/jour sur les " + ForecastCalculator.RECENT_WINDOW_DAYS + " derniers jours contre "
                + decimal(forecast.averageDailyConsumption(), 2) + "/jour en moyenne sur "
                + ForecastCalculator.CONSUMPTION_WINDOW_DAYS + " jours : la quantité peut être augmentée.";
    }
}
