package be.makerhub;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base de données des tests : un PostgreSQL jetable lancé dans Docker par Testcontainers.
 *
 * On teste ainsi le vrai SQL (migrations Flyway, seed de démo, pgcrypto) plutôt qu'une base
 * en mémoire, sans dépendre de la base de développement. @ServiceConnection remplace
 * automatiquement l'URL, l'utilisateur et le mot de passe de application.yaml.
 * Spring met le contexte en cache : un seul conteneur sert à toutes les classes de test.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // Même image que docker-compose.yml, pour tester sur la version utilisée en production
    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer("postgres:17-alpine");
    }
}
