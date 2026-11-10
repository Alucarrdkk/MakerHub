package be.makerhub.user.dto;

import be.makerhub.user.Role;

/**
 * Utilisateur tel qu'il est renvoyé par l'API (sans mot de passe).
 */
public record UserResponse(Long id, String username, String fullName, Role role) {
}
