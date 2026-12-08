package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.EmptyUsage;

/**
 * Tests de la formule du coût estimé : coût = entrée × prix d'entrée / 1 000 000 + sortie × prix de sortie
 * / 1 000 000. Exemples chiffrés sur une vraie question à l'assistant (13 331 jetons d'entrée, 876 de sortie).
 */
class AiCostCalculatorTest {

    private final AiCostCalculator calculator = new AiCostCalculator(new AiPricing(List.of(
            price("claude-haiku-5-5", "0.10", "0.50"),
            price("claude-opus-5-5", "4.00", "20.00"),
            price("gemini-3.5-flash-lite", "0.30", "2.50"))));

    /** Haiku : 13 331 × 0,10 / 1 000 000 + 876 × 0,50 / 1 000 000 = 0,0013331 + 0,000438. */
    @Test
    void costOf_haiku_appliesInputAndOutputPrices() {
        AiCost cost = calculator.costOf("claude-haiku-5-5", new DefaultUsage(13_331, 876, 14_207));

        assertThat(cost.inputTokens()).isEqualTo(13_331);
        assertThat(cost.outputTokens()).isEqualTo(876);
        assertThat(cost.estimatedUsd()).isEqualByComparingTo("0.001771");
    }

    /** Même question avec Opus : 0,053324 + 0,01752, environ 40 fois le prix de Haiku. */
    @Test
    void costOf_opus_usesItsOwnPrices() {
        AiCost cost = calculator.costOf("claude-opus-5-5", new DefaultUsage(13_331, 876, 14_207));

        assertThat(cost.estimatedUsd()).isEqualByComparingTo("0.070844");
    }

    /**
     * Gemini compte sa réflexion à part : 876 jetons de réponse, mais un total de 14 707, donc 500 jetons de
     * réflexion. Facturée au prix de la sortie, elle est comptée : 1 376 jetons de sortie.
     */
    @Test
    void costOf_countsGeminiThinkingTokensAsOutput() {
        AiCost cost = calculator.costOf("gemini-3.5-flash-lite", new DefaultUsage(13_331, 876, 14_707));

        assertThat(cost.outputTokens()).isEqualTo(1_376);
        // 13 331 × 0,30 / 1 000 000 + 1 376 × 2,50 / 1 000 000 = 0,0039993 + 0,00344
        assertThat(cost.estimatedUsd()).isEqualByComparingTo("0.007439");
    }

    /** Modèle sans prix configuré : les jetons sont connus, le coût ne l'est pas (jamais un chiffre faux). */
    @Test
    void costOf_modelWithoutPrice_keepsTokensButNoAmount() {
        AiCost cost = calculator.costOf("gemini-3.5-flash", new DefaultUsage(1_000, 100, 1_100));

        assertThat(cost).isEqualTo(new AiCost(1_000, 100, null));
    }

    /** Aucun jeton renvoyé par le fournisseur : tout est inconnu. */
    @Test
    void costOf_withoutUsage_isUnknown() {
        assertThat(calculator.costOf("claude-opus-5-5", null)).isEqualTo(AiCost.UNKNOWN);
        assertThat(calculator.costOf("claude-opus-5-5", new EmptyUsage())).isEqualTo(AiCost.UNKNOWN);
    }

    private static AiPricing.ModelPrice price(String model, String input, String output) {
        return new AiPricing.ModelPrice(model, new BigDecimal(input), new BigDecimal(output));
    }
}
