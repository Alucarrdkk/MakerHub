package be.makerhub.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import be.makerhub.ai.AiProvider;
import be.makerhub.ai.AiStatus;
import be.makerhub.common.InvalidFieldException;
import be.makerhub.settings.dto.AppSettingsRequest;
import be.makerhub.user.UserService;

/**
 * Calcul du fournisseur d'IA effectif et validation du choix du responsable, sans Spring ni base : la ligne de
 * paramètres est simulée, la configuration de l'IA (AiStatus) est réelle, avec des clés factices.
 * Règle : le choix du responsable s'il a une clé ; sinon le défaut de la configuration (AI_PROVIDER s'il a une
 * clé, sinon le premier configuré).
 */
class AppSettingsServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T09:00:00Z"), ZoneOffset.UTC);

    private final AppSettingsRepository repository = mock(AppSettingsRepository.class);
    private final UserService userService = mock(UserService.class);

    // ---------- Fournisseur effectif ----------

    @Test
    void choiceWithKey_isTheEffectiveProvider() {
        AppSettingsService service = serviceWith(bothKeys("anthropic"), settings("google-genai"));

        assertThat(service.effectiveAiProvider()).contains(AiProvider.GOOGLE_GEN_AI);
        assertThat(service.find().aiProvider()).isEqualTo("google-genai");
        assertThat(service.find().unavailableAiChoice()).isNull();
    }

    /**
     * Clé du fournisseur choisi retirée du serveur : l'IA continue avec le défaut, sans rien bloquer, et la réponse
     * signale le choix devenu inutilisable (avertissement de la page Paramètres).
     */
    @Test
    void choiceWithoutKey_fallsBackToTheConfiguredDefault() {
        AppSettingsService service = serviceWith(onlyClaudeKey("anthropic"), settings("google-genai"));

        assertThat(service.effectiveAiProvider()).contains(AiProvider.ANTHROPIC);
        assertThat(service.find().aiProvider()).isEqualTo("anthropic");
        assertThat(service.find().unavailableAiChoice()).isEqualTo("google-genai");
    }

    /** Colonne NULL (base mise à jour, jamais choisi) : même comportement qu'avant, AI_PROVIDER. */
    @Test
    void noChoice_usesTheConfiguredDefault() {
        assertThat(serviceWith(bothKeys("google-genai"), settings(null)).effectiveAiProvider())
                .contains(AiProvider.GOOGLE_GEN_AI);
        // AI_PROVIDER sans clé : le premier fournisseur qui en a une
        assertThat(serviceWith(onlyClaudeKey("google-genai"), settings(null)).effectiveAiProvider())
                .contains(AiProvider.ANTHROPIC);
        // Rien n'a été choisi : aucun choix à signaler comme inutilisable
        assertThat(serviceWith(onlyClaudeKey("google-genai"), settings(null)).find().unavailableAiChoice()).isNull();
    }

    /** Aucune clé et AI_PROVIDER inconnu : aucun fournisseur, la page Paramètres montre la valeur brute. */
    @Test
    void noKeyAndUnknownDefault_hasNoEffectiveProviderAndShowsTheRawValue() {
        AppSettingsService service = serviceWith(noKey("openai"), settings(null));

        assertThat(service.effectiveAiProvider()).isEmpty();
        assertThat(service.find().aiProvider()).isEqualTo("openai");
    }

    // ---------- Validation du choix ----------

    @Test
    void update_withConfiguredProvider_storesIt() {
        AppSettings settings = settings(null);
        AppSettingsService service = serviceWith(bothKeys("anthropic"), settings);

        assertThat(service.update(request("google-genai"), "responsable").aiProvider()).isEqualTo("google-genai");
        assertThat(settings.getAiProvider()).isEqualTo("google-genai");
    }

    @Test
    void update_withUnknownProvider_isRefusedOnTheField() {
        AppSettingsService service = serviceWith(bothKeys("anthropic"), settings(null));

        assertThatThrownBy(() -> service.update(request("openai"), "responsable"))
                .isInstanceOfSatisfying(InvalidFieldException.class,
                        exception -> assertThat(exception.getField()).isEqualTo("aiProvider"))
                .hasMessage("Fournisseur d'IA inconnu : valeurs possibles anthropic (Claude) ou google-genai (Gemini).");
    }

    @Test
    void update_withProviderWithoutKey_isRefusedNamingItsKey() {
        AppSettingsService service = serviceWith(onlyClaudeKey("anthropic"), settings(null));

        assertThatThrownBy(() -> service.update(request("google-genai"), "responsable"))
                .isInstanceOf(InvalidFieldException.class)
                .hasMessage("Gemini n'est pas disponible : sa clé API n'est pas installée. Demandez à l'administrateur"
                        + " de l'installation d'ajouter GEMINI_API_KEY dans la configuration du serveur, puis de"
                        + " redémarrer l'application.");
    }

    /**
     * Sans aucune clé, la valeur affichée reste acceptée (le formulaire doit pouvoir être enregistré) et le choix
     * enregistré n'est pas modifié ; y compris une valeur brute inconnue de AI_PROVIDER.
     */
    @Test
    void update_withTheCurrentEffectiveValueWithoutKey_isAcceptedAndKeepsTheStoredChoice() {
        AppSettings settings = settings(null);
        AppSettingsService service = serviceWith(noKey("anthropic"), settings);

        assertThat(service.update(request("anthropic"), "responsable").aiProvider()).isEqualTo("anthropic");
        assertThat(settings.getAiProvider()).isNull();

        AppSettingsService unknownDefault = serviceWith(noKey("openai"), settings(null));
        assertThat(unknownDefault.update(request("openai"), "responsable").aiProvider()).isEqualTo("openai");
    }

    // ---------- Outils ----------

    private AppSettingsService serviceWith(AiStatus aiStatus, AppSettings settings) {
        when(repository.findById(AppSettings.SINGLE_ROW_ID)).thenReturn(Optional.of(settings));
        return new AppSettingsService(repository, userService, aiStatus, CLOCK);
    }

    /** Ligne de paramètres aux valeurs d'origine, avec ce fournisseur enregistré (null = jamais choisi). */
    private static AppSettings settings(String storedProvider) {
        AppSettings settings = new AppSettings();
        settings.update(SettingsTestData.DEFAULT_SETTINGS, storedProvider, null, Instant.EPOCH);
        return settings;
    }

    private static AppSettingsRequest request(String aiProvider) {
        ManagementSettings values = SettingsTestData.DEFAULT_SETTINGS;
        return new AppSettingsRequest(values.approvalThreshold(), values.orderMarginDays(), values.coverageDays(),
                values.unusualConsumptionRatio(), aiProvider);
    }

    private static AiStatus bothKeys(String defaultProvider) {
        return new AiStatus(defaultProvider, "sk-ant-test", "claude-opus-5-5", "gemini-key", "gemini-3.5-flash");
    }

    private static AiStatus onlyClaudeKey(String defaultProvider) {
        return new AiStatus(defaultProvider, "sk-ant-test", "claude-opus-5-5", "not-set", "gemini-3.5-flash");
    }

    private static AiStatus noKey(String defaultProvider) {
        return new AiStatus(defaultProvider, "not-set", "claude-opus-5-5", "not-set", "gemini-3.5-flash");
    }
}
