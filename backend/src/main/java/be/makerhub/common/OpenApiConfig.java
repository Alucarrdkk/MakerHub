package be.makerhub.common;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration de Swagger (springdoc).
 * Déclare l'authentification « Bearer JWT » : le bouton « Authorize » de Swagger UI permet alors
 * de coller le jeton obtenu via /api/auth/login, qui est ensuite envoyé avec chaque requête de test.
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(title = "Prévistock API", version = "1.0"),
        security = @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME))
@SecurityScheme(
        name = OpenApiConfig.BEARER_SCHEME,
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT")
public class OpenApiConfig {

    static final String BEARER_SCHEME = "bearerAuth";
}
