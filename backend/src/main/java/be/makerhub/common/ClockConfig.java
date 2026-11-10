package be.makerhub.common;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Horloge de l'application, utilisée par les calculs qui dépendent de la date du jour (prévisions).
 *
 * Pourquoi un bean plutôt que LocalDate.now() : les tests peuvent fournir une horloge FIXE
 * (Clock.fixed) et obtenir des résultats identiques quel que soit le jour où ils sont lancés.
 *
 * Le fuseau est celui de l'atelier (Bruxelles par défaut, comme les données de démo) : « aujourd'hui »
 * doit être le jour du magasinier, et non celui du serveur (souvent en UTC dans un conteneur).
 */
@Configuration
public class ClockConfig {

    @Bean
    Clock clock(@Value("${app.time-zone}") String timeZone) {
        return Clock.system(ZoneId.of(timeZone));
    }
}
