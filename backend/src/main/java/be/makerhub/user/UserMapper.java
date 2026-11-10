package be.makerhub.user;

import be.makerhub.user.dto.UserResponse;

/**
 * Conversion entité → DTO. Un mapper écrit à la main suffit ici et reste facile à lire ;
 * c'est le seul endroit où l'on choisit ce qui est exposé (jamais le hash du mot de passe).
 */
public final class UserMapper {

    private UserMapper() {
    }

    public static UserResponse toResponse(User user) {
        return new UserResponse(user.getId(), user.getUsername(), user.getFullName(), user.getRole());
    }
}
