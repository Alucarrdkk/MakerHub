package be.makerhub.security;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Filtre exécuté une fois par requête, avant les contrôleurs : il lit l'en-tête
 * {@code Authorization: Bearer <jeton>} et, si le jeton est valide, déclare l'utilisateur
 * comme authentifié pour la durée de la requête.
 *
 * Le filtre ne rejette jamais lui-même une requête : sans jeton valide, l'utilisateur reste
 * anonyme et ce sont les règles de SecurityConfig qui décident (401 si la route est protégée).
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final UserDetailsService userDetailsService;

    public JwtAuthenticationFilter(JwtService jwtService, UserDetailsService userDetailsService) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            String token = header.substring(BEARER_PREFIX.length());
            jwtService.extractValidUsername(token).ifPresent(this::authenticate);
        }
        filterChain.doFilter(request, response);
    }

    /**
     * On recharge l'utilisateur depuis la base plutôt que de faire confiance au rôle du jeton :
     * un compte supprimé ou dont le rôle a changé est ainsi pris en compte immédiatement.
     */
    private void authenticate(String username) {
        try {
            UserDetails user = userDetailsService.loadUserByUsername(username);
            var authentication = UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (UsernameNotFoundException exception) {
            // Compte supprimé depuis l'émission du jeton : la requête reste anonyme
        }
    }
}
