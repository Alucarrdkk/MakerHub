package be.makerhub.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import be.makerhub.user.Role;

/**
 * Rôle de l'utilisateur connecté, lu dans l'autorité « ROLE_… » déjà chargée par JwtAuthenticationFilter :
 * aucune requête en base. Utilisé par les contrôleurs dont la réponse dépend du rôle (notifications ciblées,
 * tableau de bord).
 */
public final class SecurityRoles {

    // Préfixe ajouté par Spring Security à chaque rôle (roles("RESPONSABLE") → "ROLE_RESPONSABLE")
    private static final String ROLE_PREFIX = "ROLE_";

    private SecurityRoles() {
    }

    /**
     * @throws IllegalStateException si l'utilisateur n'a aucun rôle de l'application : impossible pour un
     *                               utilisateur chargé par AppUserDetailsService, ce serait une erreur de programmation
     */
    public static Role roleOf(UserDetails user) {
        return user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
                .map(authority -> Role.valueOf(authority.substring(ROLE_PREFIX.length())))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Aucun rôle pour l'utilisateur " + user.getUsername()));
    }
}
