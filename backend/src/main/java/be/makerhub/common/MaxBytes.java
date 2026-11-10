package be.makerhub.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * Contrainte de validation : la chaîne, encodée en UTF-8, ne dépasse pas {@code value} octets.
 *
 * Utile pour les mots de passe : BCrypt refuse plus de 72 OCTETS, alors que @Size compte des
 * caractères (un « é » occupe 2 octets, 40 « é » font donc 80 octets malgré 40 caractères).
 * Une valeur null est acceptée : l'obligation de présence relève de @NotBlank.
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = MaxBytesValidator.class)
public @interface MaxBytes {

    int value();

    String message() default "Ne peut pas dépasser {value} octets";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
