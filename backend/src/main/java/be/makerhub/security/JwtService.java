package be.makerhub.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

import javax.crypto.SecretKey;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Création et vérification des jetons JWT.
 *
 * Un jeton est signé avec une clé secrète connue du seul serveur (HS256) : si quelqu'un modifie
 * son contenu (ex. le nom d'utilisateur), la signature ne correspond plus et le jeton est refusé.
 * Le serveur n'a donc rien à mémoriser entre deux requêtes (API « stateless »).
 */
@Service
public class JwtService {

    /**
     * Clé utilisée quand JWT_SECRET n'est pas définie (ou vide) : « docker compose up » fonctionne ainsi sans
     * aucune configuration. Elle est publique (écrite dans le dépôt), donc n'importe qui pourrait fabriquer
     * un jeton valide : un avertissement est journalisé au démarrage tant qu'elle est utilisée.
     * Seul endroit du backend où cette valeur est écrite.
     */
    static final String DEVELOPMENT_SECRET = "change-me-this-is-a-development-secret-key";

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    private final SecretKey signingKey;
    private final Duration validity;

    public JwtService(@Value("${app.jwt.secret}") String secret,
                      @Value("${app.jwt.expiration-minutes}") long expirationMinutes) {
        // hmacShaKeyFor refuse une clé de moins de 256 bits (32 octets), minimum exigé par HS256
        this.signingKey = Keys.hmacShaKeyFor(resolveSecret(secret).getBytes(StandardCharsets.UTF_8));
        this.validity = Duration.ofMinutes(expirationMinutes);
    }

    /**
     * Secret configuré, ou la clé de développement s'il est absent. On ne bloque PAS le démarrage avec la clé
     * de développement (le lancement doit rester simple pour une démo) : on prévient seulement l'exploitant.
     */
    private static String resolveSecret(String configuredSecret) {
        String secret = configuredSecret == null || configuredSecret.isBlank() ? DEVELOPMENT_SECRET : configuredSecret;
        if (secret.equals(DEVELOPMENT_SECRET)) {
            log.warn("Secret JWT de développement utilisé : n'importe qui peut forger un jeton de connexion. "
                    + "Définir la variable d'environnement JWT_SECRET (au moins 32 caractères) en production.");
        }
        return secret;
    }

    /**
     * Génère un jeton contenant uniquement le nom d'utilisateur (subject) et ses dates de validité.
     * Le rôle n'y figure pas : le backend le relit en base à chaque requête (voir JwtAuthenticationFilter)
     * et le frontend le reçoit dans la réponse du login et de /api/auth/me.
     */
    public String generateToken(String username) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(username)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(validity)))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Renvoie le nom d'utilisateur si le jeton est authentique et non expiré, sinon un Optional vide.
     * jjwt vérifie la signature et la date d'expiration lors du parsing et lève une exception en cas d'échec.
     */
    public Optional<String> extractValidUsername(String token) {
        try {
            String username = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload()
                    .getSubject();
            return Optional.ofNullable(username);
        } catch (JwtException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }
}
