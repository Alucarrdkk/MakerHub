package be.makerhub.settings;

import java.math.BigDecimal;

/**
 * Valeurs des paramètres de gestion à un instant donné, telles que les autres services les utilisent.
 * Un record immuable plutôt que l'entité : un service qui lit les paramètres ne peut pas les modifier par
 * erreur, et toutes ses règles s'appuient sur les mêmes valeurs du début à la fin de son calcul.
 *
 * @param approvalThreshold       montant total (euros, hors taxes) au-delà duquel un bon doit être approuvé
 * @param orderMarginDays         marge ajoutée au délai de livraison du produit pour le statut « à commander »
 * @param coverageDays            jours de consommation que couvre une commande après sa livraison
 * @param unusualConsumptionRatio consommation récente au-delà de ce coefficient × la moyenne = hausse inhabituelle
 */
public record ManagementSettings(
        BigDecimal approvalThreshold,
        int orderMarginDays,
        int coverageDays,
        BigDecimal unusualConsumptionRatio) {
}
