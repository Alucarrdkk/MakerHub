package be.makerhub.security;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import be.makerhub.user.User;
import be.makerhub.user.UserRepository;

/**
 * Fait le lien entre nos utilisateurs (table users) et Spring Security, qui a besoin
 * d'un UserDetails pour vérifier le mot de passe au login et connaître les droits.
 */
@Service
public class AppUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public AppUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("Utilisateur introuvable : " + username));
        // roles("RESPONSABLE") crée l'autorité "ROLE_RESPONSABLE", vérifiée par hasRole() dans SecurityConfig
        return org.springframework.security.core.userdetails.User
                .withUsername(user.getUsername())
                .password(user.getPasswordHash())
                .roles(user.getRole().name())
                .build();
    }
}
