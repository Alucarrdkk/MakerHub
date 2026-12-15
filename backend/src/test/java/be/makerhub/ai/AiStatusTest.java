package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Un fournisseur est « configuré » si SA clé est renseignée (ni vide, ni « not-set ») ; l'IA l'est si au moins un
 * fournisseur l'est. Fournisseur par défaut : AI_PROVIDER s'il est configuré, sinon le premier configuré
 * (Claude puis Gemini), sinon AI_PROVIDER tel quel.
 */
class AiStatusTest {

    private static final String CLAUDE = "claude-opus-5-5";
    private static final String GEMINI = "gemini-3.5-flash";

    // ---------- État de chaque fournisseur ----------

    @Test
    void providers_listsClaudeThenGeminiWithTheirModelAndKeyState() {
        AiStatus status = new AiStatus("anthropic", "sk-ant-test", CLAUDE, "not-set", GEMINI);

        assertThat(status.providers()).containsExactly(
                new AiProviderStatus(AiProvider.ANTHROPIC, CLAUDE, true),
                new AiProviderStatus(AiProvider.GOOGLE_GEN_AI, GEMINI, false));
        assertThat(status.statusOf(AiProvider.GOOGLE_GEN_AI).configured()).isFalse();
    }

    @Test
    void key_notSetBlankOrMissing_isNotConfigured() {
        for (String key : new String[] {"not-set", " not-set ", "", "   ", null}) {
            AiStatus status = new AiStatus("anthropic", key, CLAUDE, key, GEMINI);

            assertThat(status.isConfigured()).as("clé « %s »", key).isFalse();
            assertThat(status.providers()).noneMatch(AiProviderStatus::configured);
        }
    }

    // ---------- Aucun fournisseur configuré ----------

    @Test
    void noKey_isNotConfiguredButShowsTheRequestedDefaultAndItsModel() {
        AiStatus claude = new AiStatus("anthropic", "not-set", CLAUDE, "not-set", GEMINI);
        AiStatus gemini = new AiStatus("google-genai", "not-set", CLAUDE, "not-set", GEMINI);

        assertThat(claude.isConfigured()).isFalse();
        assertThat(claude.idToDisplay(claude.defaultProvider())).isEqualTo("anthropic");
        assertThat(claude.modelToDisplay(claude.defaultProvider())).isEqualTo(CLAUDE);
        assertThat(gemini.idToDisplay(gemini.defaultProvider())).isEqualTo("google-genai");
        assertThat(gemini.modelToDisplay(gemini.defaultProvider())).isEqualTo(GEMINI);
    }

    @Test
    void unknownDefault_withoutKey_isShownAsIsWithoutModel() {
        AiStatus status = new AiStatus("openai", "not-set", CLAUDE, "not-set", GEMINI);

        assertThat(status.isConfigured()).isFalse();
        assertThat(status.defaultProvider()).isEmpty();
        assertThat(status.idToDisplay(status.defaultProvider())).isEqualTo("openai");
        assertThat(status.modelToDisplay(status.defaultProvider())).isEmpty();
    }

    // ---------- Un seul fournisseur configuré ----------

    @Test
    void requestedDefaultWithKey_isTheDefault() {
        AiStatus status = new AiStatus("anthropic", "sk-ant-test", CLAUDE, "not-set", GEMINI);

        assertThat(status.isConfigured()).isTrue();
        assertThat(status.defaultProvider()).contains(AiProvider.ANTHROPIC);
        assertThat(status.modelToDisplay(status.defaultProvider())).isEqualTo(CLAUDE);
    }

    /** AI_PROVIDER sans clé : l'autre fournisseur, qui en a une, répond par défaut. */
    @Test
    void requestedDefaultWithoutKey_fallsBackToTheConfiguredProvider() {
        AiStatus geminiOnly = new AiStatus("anthropic", "not-set", CLAUDE, "gemini-key", GEMINI);
        AiStatus claudeOnly = new AiStatus("google-genai", "sk-ant-test", CLAUDE, "not-set", GEMINI);

        assertThat(geminiOnly.defaultProvider()).contains(AiProvider.GOOGLE_GEN_AI);
        assertThat(geminiOnly.modelToDisplay(geminiOnly.defaultProvider())).isEqualTo(GEMINI);
        assertThat(claudeOnly.defaultProvider()).contains(AiProvider.ANTHROPIC);
        assertThat(claudeOnly.modelToDisplay(claudeOnly.defaultProvider())).isEqualTo(CLAUDE);
    }

    @Test
    void unknownDefault_fallsBackToTheConfiguredProvider() {
        AiStatus status = new AiStatus("openai", "not-set", CLAUDE, "gemini-key", GEMINI);

        assertThat(status.isConfigured()).isTrue();
        assertThat(status.idToDisplay(status.defaultProvider())).isEqualTo("google-genai");
    }

    // ---------- Deux fournisseurs configurés ----------

    @Test
    void bothKeys_requestedDefaultWins() {
        AiStatus gemini = new AiStatus("google-genai", "sk-ant-test", CLAUDE, "gemini-key", GEMINI);
        AiStatus claude = new AiStatus("anthropic", "sk-ant-test", CLAUDE, "gemini-key", GEMINI);

        assertThat(gemini.defaultProvider()).contains(AiProvider.GOOGLE_GEN_AI);
        assertThat(claude.defaultProvider()).contains(AiProvider.ANTHROPIC);
        assertThat(gemini.providers()).allMatch(AiProviderStatus::configured);
    }

    /** AI_PROVIDER inconnu mais deux clés : le premier dans l'ordre (Claude). */
    @Test
    void bothKeys_unknownDefault_takesClaudeFirst() {
        AiStatus status = new AiStatus("openai", "sk-ant-test", CLAUDE, "gemini-key", GEMINI);

        assertThat(status.defaultProvider()).contains(AiProvider.ANTHROPIC);
    }
}
