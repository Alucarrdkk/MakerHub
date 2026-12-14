package be.makerhub.product.dto;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * Contrainte de validation : l'entier reçu est un taux de TVA belge (0, 6, 12 ou 21 %, voir VatRate).
 * Une contrainte dédiée plutôt qu'une vérification dans le service : l'erreur passe par le même chemin que
 * les autres champs (@Valid → GlobalExceptionHandler), avec un message par champ pour le formulaire.
 * Une valeur null est acceptée : l'obligation de présence relève de @NotNull.
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidVatRateValidator.class)
public @interface ValidVatRate {

    String message() default "Taux de TVA invalide : 0, 6, 12 ou 21 %";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
