package be.makerhub.settings;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Accès à la table app_settings (une seule ligne, lue par sa clé primaire).
 */
public interface AppSettingsRepository extends JpaRepository<AppSettings, Short> {
}
