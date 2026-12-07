package be.makerhub.settings;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.FrenchFormat;
import be.makerhub.settings.dto.AppSettingsRequest;
import be.makerhub.settings.dto.AppSettingsResponse;
import be.makerhub.user.UserService;

/**
 * Paramètres de gestion : seule source des valeurs réglables (seuil d'approbation, marge de commande, couverture,
 * coefficient de consommation inhabituelle), utilisées par les prévisions, les propositions, l'approbation des
 * bons et l'assistant IA.
 *
 * Pas de cache : chaque appel relit la ligne par sa clé primaire (requête immédiate). Un changement s'applique
 * donc dès l'action suivante, sans redémarrage ni invalidation à gérer. Dans une même transaction, Hibernate
 * renvoie la ligne déjà lue : un calcul s'appuie sur les mêmes valeurs du début à la fin.
 *
 * Modification : dernière écriture gagnante, sans verrou optimiste. Deux responsables qui enregistrent en même
 * temps envoient chacun un formulaire complet ; le second remplace le premier, ce qui reste cohérent.
 */
@Service
@Transactional(readOnly = true)
public class AppSettingsService {

    private static final Logger log = LoggerFactory.getLogger(AppSettingsService.class);

    private final AppSettingsRepository appSettingsRepository;
    private final UserService userService;
    private final Clock clock;

    public AppSettingsService(AppSettingsRepository appSettingsRepository, UserService userService, Clock clock) {
        this.appSettingsRepository = appSettingsRepository;
        this.userService = userService;
        this.clock = clock;
    }

    /** Valeurs actuelles, à appliquer par les autres services. */
    public ManagementSettings current() {
        return getSettings().toValues();
    }

    /** Paramètres pour l'API, avec l'auteur et la date de la dernière modification. */
    public AppSettingsResponse find() {
        return AppSettingsMapper.toResponse(getSettings());
    }

    /**
     * Remplace toutes les valeurs (route réservée au responsable, voir SecurityConfig) et enregistre l'auteur.
     * Les bons déjà à approuver le restent, même si le nouveau seuil est plus élevé : la décision du responsable
     * porte sur la demande telle qu'elle a été faite.
     *
     * @param username utilisateur connecté, enregistré comme auteur de la modification
     */
    @Transactional
    public AppSettingsResponse update(AppSettingsRequest request, String username) {
        AppSettings settings = getSettings();
        ManagementSettings before = settings.toValues();
        settings.update(AppSettingsMapper.toValues(request), userService.getByUsername(username), clock.instant());
        log.info("Paramètres modifiés par {} : {}", username, describeChanges(before, settings.toValues()));
        // Pas besoin de save() : l'entité est suivie par JPA et sera mise à jour à la fin de la transaction
        return AppSettingsMapper.toResponse(settings);
    }

    /**
     * La ligne est créée par la migration V9 et la base interdit d'en ajouter une autre : son absence est une
     * erreur d'installation (base non migrée), pas une donnée introuvable à signaler à l'utilisateur.
     */
    private AppSettings getSettings() {
        return appSettingsRepository.findById(AppSettings.SINGLE_ROW_ID)
                .orElseThrow(() -> new IllegalStateException(
                        "Paramètres de gestion absents : la migration V9 (table app_settings) n'a pas été appliquée"));
    }

    /** « coverageDays 14 → 30, approvalThreshold 500,00 € → 600,00 € » ; seules les valeurs changées sont citées. */
    private static String describeChanges(ManagementSettings before, ManagementSettings after) {
        List<String> changes = new ArrayList<>();
        if (before.approvalThreshold().compareTo(after.approvalThreshold()) != 0) {
            changes.add("approvalThreshold " + FrenchFormat.amount(before.approvalThreshold())
                    + " → " + FrenchFormat.amount(after.approvalThreshold()));
        }
        if (before.orderMarginDays() != after.orderMarginDays()) {
            changes.add("orderMarginDays " + before.orderMarginDays() + " → " + after.orderMarginDays());
        }
        if (before.coverageDays() != after.coverageDays()) {
            changes.add("coverageDays " + before.coverageDays() + " → " + after.coverageDays());
        }
        if (before.unusualConsumptionRatio().compareTo(after.unusualConsumptionRatio()) != 0) {
            changes.add("unusualConsumptionRatio " + before.unusualConsumptionRatio()
                    + " → " + after.unusualConsumptionRatio());
        }
        return changes.isEmpty() ? "aucune valeur changée" : String.join(", ", changes);
    }
}
