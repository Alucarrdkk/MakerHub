package be.makerhub.auth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Identifiants envoyés par le formulaire de connexion.
 */
public record LoginRequest(
        @NotBlank(message = "Le nom d'utilisateur est obligatoire")
        String username,

        @NotBlank(message = "Le mot de passe est obligatoire")
        String password) {
}
