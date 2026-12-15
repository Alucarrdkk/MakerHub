package be.makerhub.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Configuration de la sécurité de l'API : authentification par jeton JWT, sans session.
 *
 * Parcours d'une requête :
 * 1. JwtAuthenticationFilter lit le jeton et, s'il est valide, authentifie l'utilisateur ;
 * 2. les règles authorizeHttpRequests décident si la route est accessible ;
 * 3. en cas de refus, SecurityErrorHandler renvoie un 401 (pas connecté) ou un 403 (rôle insuffisant).
 */
@Configuration
public class SecurityConfig {

    private static final String[] PUBLIC_URLS = {
            "/api/auth/login",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/v3/api-docs/**",
            // Page d'erreur interne de Spring Boot : la laisser ouverte évite qu'une erreur 500
            // soit masquée par un 401
            "/error"
    };

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService,
                                            UserDetailsService userDetailsService,
                                            SecurityErrorHandler securityErrorHandler) throws Exception {
        // Créé ici et non déclaré comme @Component : sinon Spring Boot l'enregistrerait
        // une seconde fois comme filtre de servlet, en dehors de la chaîne de sécurité
        JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(jwtService, userDetailsService);

        return http
                // Le jeton est envoyé dans un en-tête, pas dans un cookie : pas de risque CSRF
                .csrf(AbstractHttpConfigurer::disable)
                // Aucune session HTTP : chaque requête doit porter son jeton
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Toutes les règles « ce rôle n'a jamais accès à cette route » sont ici, à un seul endroit.
                // La règle qui dépend des données (validation d'un bon au-delà du seuil d'approbation) est
                // vérifiée par l'entité PurchaseOrder : cette configuration ne voit que l'URL.
                // Un refus de route a lieu AVANT la lecture du bon : un magasinier reçoit 403, jamais 404 ni 409.
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_URLS).permitAll()
                        .requestMatchers("/api/users/**").hasRole("RESPONSABLE")
                        // Décider d'un bon soumis et annuler un bon validé engagent l'atelier : responsable seul
                        .requestMatchers(HttpMethod.POST, "/api/purchase-orders/*/approve",
                                "/api/purchase-orders/*/reject", "/api/purchase-orders/*/cancel").hasRole("RESPONSABLE")
                        // Fournisseurs : consultation pour tous, création / modification / suppression par le responsable
                        .requestMatchers(HttpMethod.POST, "/api/suppliers").hasRole("RESPONSABLE")
                        .requestMatchers(HttpMethod.PUT, "/api/suppliers/*").hasRole("RESPONSABLE")
                        .requestMatchers(HttpMethod.DELETE, "/api/suppliers/*").hasRole("RESPONSABLE")
                        // Paramètres de gestion : consultation pour tous, modification par le responsable
                        .requestMatchers(HttpMethod.PUT, "/api/settings").hasRole("RESPONSABLE")
                        // Coût de l'IA : le responsable choisit le fournisseur et le paie, lui seul suit la dépense
                        .requestMatchers("/api/ai-usage/**").hasRole("RESPONSABLE")
                        // Fiche de l'entreprise (nom imprimé sur les bons) : consultation pour tous, modification par le responsable
                        .requestMatchers(HttpMethod.PUT, "/api/company").hasRole("RESPONSABLE")
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(securityErrorHandler)
                        .accessDeniedHandler(securityErrorHandler))
                // Notre filtre doit passer avant le filtre standard d'authentification de Spring
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    /** BCrypt : hachage lent et salé, adapté aux mots de passe (même format que le seed SQL via pgcrypto). */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Vérifie un couple identifiant / mot de passe au login : charge l'utilisateur via
     * UserDetailsService puis compare le mot de passe au hash avec le PasswordEncoder.
     */
    @Bean
    AuthenticationManager authenticationManager(UserDetailsService userDetailsService,
                                                PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }
}
