package be.makerhub.product.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import be.makerhub.product.VatRate;

/**
 * Vérification associée à {@link ValidVatRate}, appelée automatiquement par Bean Validation lors d'un @Valid.
 * La liste des taux acceptés vient de VatRate : une seule source, pas de liste recopiée ici.
 */
public class ValidVatRateValidator implements ConstraintValidator<ValidVatRate, Integer> {

    @Override
    public boolean isValid(Integer value, ConstraintValidatorContext context) {
        return value == null || VatRate.fromPercent(value).isPresent();
    }
}
