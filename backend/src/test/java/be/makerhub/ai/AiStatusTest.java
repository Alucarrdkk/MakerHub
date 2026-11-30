package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * « IA configurée » = fournisseur connu ET clé de CE fournisseur renseignée (ni vide, ni « not-set »).
 */
class AiStatusTest {

    private static final String CLAUDE = "claude-opus-5-5";
    private static final String GEMINI = "gemini-3.5-flash";

    @Test
    void anthropic_withKey_isConfiguredWithClaudeModel() {
        AiStatus status = new AiStatus("anthropic", "sk-ant-test", CLAUDE, "not-set", GEMINI);

        assertThat(status.isConfigured()).isTrue();
        assertThat(status.provider()).isEqualTo("anthropic");
        assertThat(status.model()).isEqualTo(CLAUDE);
    }

    @Test
    void anthropic_withNotSetKey_isNotConfiguredButKeepsProviderAndModel() {
        AiStatus status = new AiStatus("anthropic", "not-set", CLAUDE, "not-set", GEMINI);

        assertThat(status.isConfigured()).isFalse();
        assertThat(status.provider()).isEqualTo("anthropic");
        assertThat(status.model()).isEqualTo(CLAUDE);
    }

    @Test
    void anthropic_withNotSetKeySurroundedBySpaces_isNotConfigured() {
        assertThat(new AiStatus("anthropic", " not-set ", CLAUDE, "not-set", GEMINI).isConfigured()).isFalse();
    }

    @Test
    void anthropic_withBlankOrMissingKey_isNotConfigured() {
        assertThat(new AiStatus("anthropic", "", CLAUDE, "not-set", GEMINI).isConfigured()).isFalse();
        assertThat(new AiStatus("anthropic", "   ", CLAUDE, "not-set", GEMINI).isConfigured()).isFalse();
        assertThat(new AiStatus("anthropic", null, CLAUDE, "not-set", GEMINI).isConfigured()).isFalse();
    }

    /** Seule la clé du fournisseur CHOISI compte : une clé Gemini ne configure pas Claude. */
    @Test
    void anthropic_withOnlyGeminiKey_isNotConfigured() {
        assertThat(new AiStatus("anthropic", "not-set", CLAUDE, "gemini-key", GEMINI).isConfigured()).isFalse();
    }

    @Test
    void googleGenAi_withKey_isConfiguredWithGeminiModel() {
        AiStatus status = new AiStatus("google-genai", "not-set", CLAUDE, "gemini-key", GEMINI);

        assertThat(status.isConfigured()).isTrue();
        assertThat(status.provider()).isEqualTo("google-genai");
        assertThat(status.model()).isEqualTo(GEMINI);
    }

    @Test
    void googleGenAi_withOnlyAnthropicKey_isNotConfigured() {
        assertThat(new AiStatus("google-genai", "sk-ant-test", CLAUDE, "not-set", GEMINI).isConfigured()).isFalse();
    }

    @Test
    void unknownProvider_isNotConfiguredEvenWithKeys() {
        AiStatus status = new AiStatus("openai", "sk-ant-test", CLAUDE, "gemini-key", GEMINI);

        assertThat(status.isConfigured()).isFalse();
        assertThat(status.provider()).isEqualTo("openai");
        assertThat(status.model()).isEmpty();
    }
}
