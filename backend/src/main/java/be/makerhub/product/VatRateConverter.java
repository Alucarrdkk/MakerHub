package be.makerhub.product;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Conversion JPA entre l'énumération VatRate et la colonne SMALLINT vat_rate (pourcentage entier).
 * On stocke le pourcentage et non le nom de la constante (@Enumerated) : la colonne reste lisible (21, 6…)
 * et la contrainte CHECK de la base peut porter sur les vraies valeurs.
 * Short : type Java exact d'une colonne SMALLINT, accepté tel quel par la validation du schéma (ddl-auto: validate).
 * Appliquée explicitement par @Convert sur Product et PurchaseOrderLine.
 */
@Converter
public class VatRateConverter implements AttributeConverter<VatRate, Short> {

    @Override
    public Short convertToDatabaseColumn(VatRate vatRate) {
        return vatRate == null ? null : (short) vatRate.percent();
    }

    @Override
    public VatRate convertToEntityAttribute(Short percent) {
        return percent == null ? null : VatRate.ofPercent(percent);
    }
}
