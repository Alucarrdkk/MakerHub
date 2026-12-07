package be.makerhub.settings.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Nouvelles valeurs des paramètres de gestion, toutes obligatoires (la page envoie le formulaire complet).
 * Mêmes bornes que les contraintes CHECK de la migration V9 : une valeur refusée ici l'aurait été par la base,
 * mais avec un message clair par champ (400) au lieu d'une erreur technique.
 * Types objets (Integer, BigDecimal) : un champ absent arrive null et déclenche @NotNull au lieu de valoir 0.
 * aiProvider : seule sa présence est vérifiée ici ; qu'il soit connu et ait une clé API dépend du serveur, c'est donc
 * AppSettingsService qui le vérifie (400 au même format, voir InvalidFieldException).
 */
public record AppSettingsRequest(
        // @Digits reflète la colonne NUMERIC(12, 2) : 2 décimales au plus (centimes)
        @NotNull(message = "Le seuil d'approbation est obligatoire")
        @DecimalMin(value = "0", message = "Le seuil d'approbation ne peut pas être négatif")
        @DecimalMax(value = "1000000", message = "Le seuil d'approbation ne peut pas dépasser 1 000 000 €")
        @Digits(integer = 7, fraction = 2, message = "Le seuil d'approbation doit avoir au plus 2 décimales")
        BigDecimal approvalThreshold,

        @NotNull(message = "La marge de commande est obligatoire")
        @Min(value = 0, message = "La marge de commande ne peut pas être négative")
        @Max(value = 60, message = "La marge de commande ne peut pas dépasser 60 jours")
        Integer orderMarginDays,

        @NotNull(message = "La couverture est obligatoire")
        @Min(value = 1, message = "La couverture doit être d'au moins 1 jour")
        @Max(value = 180, message = "La couverture ne peut pas dépasser 180 jours")
        Integer coverageDays,

        // Strictement au-dessus de 1 : à 1, la moindre variation de consommation serait signalée
        @NotNull(message = "Le coefficient de consommation inhabituelle est obligatoire")
        @DecimalMin(value = "1.10", message = "Le coefficient de consommation inhabituelle doit être d'au moins 1,10")
        @DecimalMax(value = "5.00", message = "Le coefficient de consommation inhabituelle ne peut pas dépasser 5,00")
        @Digits(integer = 1, fraction = 2,
                message = "Le coefficient de consommation inhabituelle doit avoir au plus 2 décimales")
        BigDecimal unusualConsumptionRatio,

        // Texte plutôt qu'énumération : une valeur inconnue reçoit un message clair sous le champ, au lieu de
        // l'erreur générique de lecture du JSON
        @NotBlank(message = "Choisissez le fournisseur d'IA qui rédigera les réponses et les rapports.")
        String aiProvider) {
}
