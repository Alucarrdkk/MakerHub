package be.makerhub.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.ai.chat.metadata.Usage;
import org.springframework.stereotype.Component;

/**
 * Calcule le coût estimé d'une question à partir des jetons renvoyés par le fournisseur :
 *
 * <pre>
 * coût = jetons d'entrée × prix d'entrée / 1 000 000 + jetons de sortie × prix de sortie / 1 000 000
 * </pre>
 *
 * Jetons de sortie facturés = total − entrée, et non le seul nombre de jetons de la réponse : Gemini compte sa
 * réflexion à part (le total l'inclut), alors que Claude l'inclut déjà dans sa sortie. Les deux fournisseurs
 * facturent la réflexion au prix de la sortie. Le cache de prompt n'est pas utilisé par l'application : tous
 * les jetons d'entrée sont comptés au prix normal.
 */
@Component
public class AiCostCalculator {

    private static final BigDecimal ONE_MILLION = BigDecimal.valueOf(1_000_000);
    /** Six décimales : le coût d'une question se compte en millièmes de centime. */
    private static final int SCALE = 6;

    private final AiPricing pricing;

    public AiCostCalculator(AiPricing pricing) {
        this.pricing = pricing;
    }

    /**
     * @param model modèle qui a répondu
     * @param usage jetons cumulés de la question (Spring AI additionne les tours de la boucle d'outils) ;
     *              null ou vide si le fournisseur ne les a pas renvoyés
     */
    public AiCost costOf(String model, Usage usage) {
        if (isEmpty(usage)) {
            return AiCost.UNKNOWN;
        }
        int inputTokens = usage.getPromptTokens();
        int outputTokens = billedOutputTokens(usage);
        BigDecimal estimatedUsd = pricing.priceOf(model)
                .map(price -> price(inputTokens, price.inputPerMillion())
                        .add(price(outputTokens, price.outputPerMillion()))
                        .setScale(SCALE, RoundingMode.HALF_UP))
                .orElse(null);
        return new AiCost(inputTokens, outputTokens, estimatedUsd);
    }

    /** Aucun jeton indiqué : réponse sans métadonnées (ex. refus vide) ou fournisseur muet. */
    private static boolean isEmpty(Usage usage) {
        return usage == null || usage.getPromptTokens() == null || usage.getPromptTokens() == 0;
    }

    /** Total − entrée (réflexion de Gemini comprise) ; à défaut de total cohérent, les jetons de la réponse. */
    private static int billedOutputTokens(Usage usage) {
        int completion = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        Integer total = usage.getTotalTokens();
        if (total == null) {
            return completion;
        }
        return Math.max(completion, total - usage.getPromptTokens());
    }

    private static BigDecimal price(int tokens, BigDecimal pricePerMillion) {
        return BigDecimal.valueOf(tokens).multiply(pricePerMillion).divide(ONE_MILLION, SCALE + 2,
                RoundingMode.HALF_UP);
    }
}
