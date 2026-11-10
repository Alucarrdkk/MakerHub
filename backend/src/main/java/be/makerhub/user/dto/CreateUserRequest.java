package be.makerhub.user.dto;

import be.makerhub.common.MaxBytes;
import be.makerhub.user.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Données reçues pour créer un compte.
 * Le mot de passe est limité à 72 octets car BCrypt refuse de hacher au-delà (voir {@link MaxBytes}).
 */
public record CreateUserRequest(
        @NotBlank(message = "Le nom d'utilisateur est obligatoire")
        @Size(min = 3, max = 50, message = "Le nom d'utilisateur doit contenir entre 3 et 50 caractères")
        String username,

        @NotBlank(message = "Le mot de passe est obligatoire")
        @Size(min = 8, message = "Le mot de passe doit contenir au moins 8 caractères")
        @MaxBytes(value = 72, message = UserValidationMessages.PASSWORD_TOO_LONG)
        String password,

        @NotBlank(message = "Le nom complet est obligatoire")
        @Size(max = 100, message = "Le nom complet ne peut pas dépasser 100 caractères")
        String fullName,

        @NotNull(message = "Le rôle est obligatoire")
        Role role) {
}
