package be.makerhub.product.dto;

import static be.makerhub.common.QuantityLimits.MAX_QUANTITY;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Données reçues pour créer ou modifier un produit.
 * Le stock actuel n'en fait pas partie : il ne change que par un mouvement de stock.
 * Types objets (Integer, BigDecimal, Long) : un champ absent arrive null et déclenche @NotNull.
 */
public record ProductRequest(
        @NotBlank(message = "La référence est obligatoire")
        @Size(max = 30, message = "La référence ne peut pas dépasser 30 caractères")
        String sku,

        @NotBlank(message = "Le nom est obligatoire")
        @Size(max = 150, message = "Le nom ne peut pas dépasser 150 caractères")
        String name,

        @NotBlank(message = "L'unité est obligatoire")
        @Size(max = 20, message = "L'unité ne peut pas dépasser 20 caractères")
        String unit,

        // Borne haute commune aux quantités (QuantityLimits) : un seuil ou un conditionnement démesuré ferait
        // déborder le calcul de la quantité proposée (OrderQuantityCalculator)
        @NotNull(message = "Le seuil minimum est obligatoire")
        @Min(value = 0, message = "Le seuil minimum ne peut pas être négatif")
        @Max(value = MAX_QUANTITY, message = "Le seuil minimum ne peut pas dépasser 1 000 000")
        Integer minThreshold,

        @NotNull(message = "Le conditionnement est obligatoire")
        @Min(value = 1, message = "Le conditionnement doit être d'au moins 1")
        @Max(value = MAX_QUANTITY, message = "Le conditionnement ne peut pas dépasser 1 000 000")
        Integer packSize,

        // @Digits reflète la colonne NUMERIC(10, 2) : 8 chiffres avant la virgule, 2 après
        @NotNull(message = "Le prix unitaire est obligatoire")
        @DecimalMin(value = "0", message = "Le prix unitaire ne peut pas être négatif")
        @Digits(integer = 8, fraction = 2, message = "Le prix unitaire doit avoir au plus 2 décimales (et 8 chiffres avant la virgule)")
        BigDecimal unitPrice,

        // Pourcentage entier ; seuls les taux belges sont acceptés (VatRate)
        @NotNull(message = "Le taux de TVA est obligatoire")
        @ValidVatRate
        Integer vatRate,

        // Délai propre au produit, seul utilisé par les calculs ; le formulaire le pré-remplit avec le délai
        // habituel du fournisseur. Mêmes bornes que la colonne (contrainte ck_products_lead_time_days, V13)
        @NotNull(message = "Le délai de livraison est obligatoire")
        @Min(value = 0, message = "Le délai doit être compris entre 0 et 365 jours")
        @Max(value = 365, message = "Le délai doit être compris entre 0 et 365 jours")
        Integer leadTimeDays,

        @NotNull(message = "Le fournisseur est obligatoire")
        Long supplierId) {
}
