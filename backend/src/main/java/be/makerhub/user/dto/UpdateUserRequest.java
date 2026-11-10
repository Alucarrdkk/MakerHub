package be.makerhub.user.dto;

import be.makerhub.common.MaxBytes;
import be.makerhub.user.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Données reçues pour modifier un compte. Le nom d'utilisateur n'est pas modifiable.
 * Le mot de passe est facultatif : null ou vide signifie « inchangé ». @Size refuserait
 * la chaîne vide, d'où l'expression régulière « vide OU au moins 8 caractères ».
 */
public record UpdateUserRequest(
        @NotBlank(message = "Le nom complet est obligatoire")
        @Size(max = 100, message = "Le nom complet ne peut pas dépasser 100 caractères")
        String fullName,

        @NotNull(message = "Le rôle est obligatoire")
        Role role,

        @Pattern(regexp = "^$|^.{8,}$", message = "Le mot de passe doit contenir au moins 8 caractères")
        @MaxBytes(value = 72, message = UserValidationMessages.PASSWORD_TOO_LONG)
        String password) {
}
