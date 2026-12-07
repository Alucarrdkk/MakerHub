package be.makerhub.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Tests unitaires de JwtService, sans Spring : on instancie directement le service.
 */
@ExtendWith(OutputCaptureExtension.class)
class JwtServiceTest {

    private static final String SECRET = "test-secret-key-with-at-least-32-characters";
    private static final String OTHER_SECRET = "another-secret-key-with-at-least-32-chars";

    private final JwtService jwtService = new JwtService(SECRET, 60);

    @Test
    void extractValidUsername_whenTokenIsGeneratedByService_returnsUsername() {
        String token = jwtService.generateToken("magasinier");

        assertThat(jwtService.extractValidUsername(token)).contains("magasinier");
    }

    @Test
    void extractValidUsername_whenTokenIsExpired_returnsEmpty() {
        // Durée de validité négative : le jeton est déjà expiré au moment de sa création
        JwtService expiredTokenService = new JwtService(SECRET, -1);
        String token = expiredTokenService.generateToken("magasinier");

        assertThat(jwtService.extractValidUsername(token)).isEmpty();
    }

    @Test
    void extractValidUsername_whenPayloadIsTampered_returnsEmpty() {
        String token = jwtService.generateToken("magasinier");
        // Un attaquant remplace le contenu du jeton pour se faire passer pour le responsable,
        // en gardant l'en-tête et la signature d'origine
        String[] parts = token.split("\\.");
        String forgedPayload = base64Url("{\"sub\":\"responsable\"}");
        String forgedToken = parts[0] + "." + forgedPayload + "." + parts[2];

        assertThat(jwtService.extractValidUsername(forgedToken)).isEmpty();
    }

    @Test
    void extractValidUsername_whenSignedWithAnotherKey_returnsEmpty() {
        JwtService otherServer = new JwtService(OTHER_SECRET, 60);
        String token = otherServer.generateToken("responsable");

        assertThat(jwtService.extractValidUsername(token)).isEmpty();
    }

    @Test
    void extractValidUsername_whenTokenIsNotAJwt_returnsEmpty() {
        assertThat(jwtService.extractValidUsername("not-a-jwt")).isEmpty();
        assertThat(jwtService.extractValidUsername("")).isEmpty();
    }

    @Test
    void generateToken_containsUsernameButNoRole() {
        String token = jwtService.generateToken("magasinier");
        // La partie centrale du jeton (payload) est du JSON encodé en Base64 URL, lisible par tous
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);

        assertThat(payload).contains("\"sub\":\"magasinier\"").doesNotContain("role");
    }

    // ---------- Clé de développement ----------

    @Test
    void constructor_withDevelopmentSecret_logsWarning(CapturedOutput output) {
        JwtService developmentService = new JwtService(JwtService.DEVELOPMENT_SECRET, 60);

        assertThat(output).contains("Secret JWT de développement", "JWT_SECRET");
        assertThat(developmentService.extractValidUsername(developmentService.generateToken("magasinier")))
                .contains("magasinier");
    }

    @Test
    void constructor_withBlankSecret_fallsBackToDevelopmentSecretAndWarns(CapturedOutput output) {
        // Variable JWT_SECRET vide : on démarre quand même, avec la clé de développement
        JwtService blankSecretService = new JwtService("  ", 60);
        JwtService developmentService = new JwtService(JwtService.DEVELOPMENT_SECRET, 60);

        assertThat(output).contains("Secret JWT de développement");
        assertThat(developmentService.extractValidUsername(blankSecretService.generateToken("magasinier")))
                .contains("magasinier");
    }

    @Test
    void constructor_withCustomSecret_doesNotWarn(CapturedOutput output) {
        new JwtService(SECRET, 60);

        assertThat(output).doesNotContain("Secret JWT de développement");
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
