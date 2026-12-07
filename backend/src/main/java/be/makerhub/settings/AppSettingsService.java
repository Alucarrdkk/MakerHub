package be.makerhub.settings;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.ai.AiProvider;
import be.makerhub.ai.AiStatus;
import be.makerhub.common.FrenchFormat;
import be.makerhub.common.InvalidFieldException;
import be.makerhub.settings.dto.AppSettingsRequest;
import be.makerhub.settings.dto.AppSettingsResponse;
import be.makerhub.user.UserService;

/**
 * Paramètres de gestion : seule source des valeurs réglables (seuil d'approbation, marge de commande, couverture,
 * coefficient de consommation inhabituelle, fournisseur d'IA), utilisées par les prévisions, les propositions,
 * l'approbation des bons, l'assistant IA et le rapport hebdomadaire.
 *
 * Pas de cache : chaque appel relit la ligne par sa clé primaire (requête immédiate). Un changement s'applique
 * donc dès l'action suivante, sans redémarrage ni invalidation à gérer. Dans une même transaction, Hibernate
 * renvoie la ligne déjà lue : un calcul s'appuie sur les mêmes valeurs du début à la fin.
 *
 * Modification : dernière écriture gagnante, sans verrou optimiste. Deux responsables qui enregistrent en même
 * temps envoient chacun un formulaire complet ; le second remplace le premier, ce qui reste cohérent.
 *
 * Dépendances : AiStatus (configuration lue au démarrage, sans aucune dépendance) suffit pour valider et calculer
 * le fournisseur d'IA. Ce service ne dépend d'aucun service métier ni d'AiClient, qui dépendent de lui : pas de cycle.
 */
@Service
@Transactional(readOnly = true)
public class AppSettingsService {

    static final String AI_PROVIDER_FIELD = "aiProvider";

    private static final Logger log = LoggerFactory.getLogger(AppSettingsService.class);

    private final AppSettingsRepository appSettingsRepository;
    private final UserService userService;
    private final AiStatus aiStatus;
    private final Clock clock;

    public AppSettingsService(AppSettingsRepository appSettingsRepository, UserService userService,
                              AiStatus aiStatus, Clock clock) {
        this.appSettingsRepository = appSettingsRepository;
        this.userService = userService;
        this.aiStatus = aiStatus;
        this.clock = clock;
    }

    /** Valeurs actuelles, à appliquer par les autres services. */
    public ManagementSettings current() {
        return getSettings().toValues();
    }

    /**
     * Fournisseur d'IA EFFECTIF, celui qui rédige les réponses de l'assistant et les rapports hebdomadaires.
     * SEUL endroit où il est calculé (AiClient, l'état de l'assistant et la page Paramètres s'en servent) :
     * le choix du responsable s'il a une clé API ; sinon le fournisseur par défaut de la configuration (AI_PROVIDER
     * s'il a une clé, sinon le premier qui en a une, voir AiStatus). Ainsi une clé retirée du serveur ne bloque
     * pas l'IA tant qu'un autre fournisseur est configuré, et une base mise à jour (colonne NULL) garde le
     * comportement d'avant.
     *
     * @return vide seulement si aucun fournisseur n'a de clé et que AI_PROVIDER est inconnu
     */
    public Optional<AiProvider> effectiveAiProvider() {
        return effectiveAiProvider(getSettings());
    }

    /** Paramètres pour l'API, avec le fournisseur d'IA effectif, l'auteur et la date de la dernière modification. */
    public AppSettingsResponse find() {
        AppSettings settings = getSettings();
        return AppSettingsMapper.toResponse(settings, effectiveAiProviderId(settings), unavailableAiChoiceId(settings));
    }

    /**
     * Remplace toutes les valeurs (route réservée au responsable, voir SecurityConfig) et enregistre l'auteur.
     * Les bons déjà à approuver le restent, même si le nouveau seuil est plus élevé : la décision du responsable
     * porte sur la demande telle qu'elle a été faite.
     *
     * @param username utilisateur connecté, enregistré comme auteur de la modification
     * @throws InvalidFieldException (400) si le fournisseur d'IA est inconnu ou n'a pas de clé API
     */
    @Transactional
    public AppSettingsResponse update(AppSettingsRequest request, String username) {
        AppSettings settings = getSettings();
        ManagementSettings before = settings.toValues();
        String providerBefore = effectiveAiProviderId(settings);
        String choiceBefore = settings.getAiProvider();
        String storedProvider = aiProviderToStore(request.aiProvider(), settings, providerBefore);
        settings.update(AppSettingsMapper.toValues(request), storedProvider,
                userService.getByUsername(username), clock.instant());
        String providerAfter = effectiveAiProviderId(settings);
        log.info("Paramètres modifiés par {} : {}", username,
                describeChanges(before, settings.toValues(), providerBefore, providerAfter,
                        choiceBefore, settings.getAiProvider()));
        // Pas besoin de save() : l'entité est suivie par JPA et sera mise à jour à la fin de la transaction
        return AppSettingsMapper.toResponse(settings, providerAfter, unavailableAiChoiceId(settings));
    }

    /**
     * Valeur à enregistrer dans la colonne ai_provider. On n'enregistre que des choix utilisables (fournisseur
     * connu ET configuré), sinon le responsable croirait avoir choisi un fournisseur qui ne répondra pas.
     *
     * Exception : la valeur déjà affichée (fournisseur effectif actuel) est toujours acceptée, même sans clé, car
     * sinon, sans aucune clé, le formulaire complet ne pourrait plus être enregistré et les autres paramètres
     * seraient bloqués. Elle ne change alors rien : le choix enregistré est conservé tel quel.
     */
    private String aiProviderToStore(String requestedId, AppSettings settings, String currentEffectiveId) {
        Optional<AiProvider> requested = AiProvider.fromId(requestedId);
        if (requested.isPresent() && aiStatus.statusOf(requested.get()).configured()) {
            return requested.get().id();
        }
        if (requestedId.equals(currentEffectiveId)) {
            return settings.getAiProvider();
        }
        if (requested.isEmpty()) {
            throw new InvalidFieldException(AI_PROVIDER_FIELD,
                    "Fournisseur d'IA inconnu : valeurs possibles " + AiProvider.acceptedIds() + ".");
        }
        AiProvider withoutKey = requested.get();
        // Le message dit QUI peut agir : le responsable n'a pas accès au .env, l'administrateur de l'installation oui.
        // Le nom de la variable est cité pour que le responsable puisse le transmettre tel quel.
        throw new InvalidFieldException(AI_PROVIDER_FIELD, withoutKey.label()
                + " n'est pas disponible : sa clé API n'est pas installée. Demandez à l'administrateur de l'installation"
                + " d'ajouter " + withoutKey.apiKeyVariable() + " dans la configuration du serveur, puis de redémarrer"
                + " l'application.");
    }

    /** Choix du responsable s'il est configuré, sinon le fournisseur par défaut (voir effectiveAiProvider()). */
    private Optional<AiProvider> effectiveAiProvider(AppSettings settings) {
        return AiProvider.fromId(settings.getAiProvider())
                .filter(chosen -> aiStatus.statusOf(chosen).configured())
                .or(aiStatus::defaultProvider);
    }

    /**
     * Choix du responsable devenu inutilisable (sa clé API a été retirée du serveur), ou null. Sans cette information,
     * le remplacement par le fournisseur par défaut serait silencieux : la page Paramètres l'affiche en avertissement.
     */
    private String unavailableAiChoiceId(AppSettings settings) {
        return AiProvider.fromId(settings.getAiProvider())
                .filter(chosen -> !aiStatus.statusOf(chosen).configured())
                .map(AiProvider::id)
                .orElse(null);
    }

    /** Identifiant affiché du fournisseur effectif (valeur brute de AI_PROVIDER s'il n'y en a aucun de connu). */
    private String effectiveAiProviderId(AppSettings settings) {
        return aiStatus.idToDisplay(effectiveAiProvider(settings));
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

    /**
     * « coverageDays 14 → 30, aiProvider anthropic → google-genai » ; seules les valeurs changées sont citées.
     * Pour l'IA, c'est le fournisseur effectif qui est comparé : c'est lui qui recevra les données de l'entreprise.
     * Si seul le choix enregistré change (premier choix explicite du fournisseur déjà utilisé par défaut), on le
     * signale aussi : AI_PROVIDER ne s'appliquera plus.
     */
    private static String describeChanges(ManagementSettings before, ManagementSettings after,
                                          String providerBefore, String providerAfter,
                                          String choiceBefore, String choiceAfter) {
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
        if (!Objects.equals(providerBefore, providerAfter)) {
            changes.add("aiProvider " + providerBefore + " → " + providerAfter);
        } else if (!Objects.equals(choiceBefore, choiceAfter)) {
            changes.add("aiProvider (choix enregistré) " + choiceBefore + " → " + choiceAfter);
        }
        return changes.isEmpty() ? "aucune valeur changée" : String.join(", ", changes);
    }
}
