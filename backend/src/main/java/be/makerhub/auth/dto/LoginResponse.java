package be.makerhub.auth.dto;

import be.makerhub.user.dto.UserResponse;

/**
 * Réponse d'une connexion réussie : le jeton à renvoyer dans l'en-tête Authorization
 * et l'utilisateur connecté, pour que le frontend puisse l'afficher sans requête supplémentaire.
 */
public record LoginResponse(String token, UserResponse user) {
}
