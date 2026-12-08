package be.makerhub.ai;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Prix des modèles d'IA, lus dans application.yaml (app.ai.pricing), en dollars par million de jetons.
 *
 * Dans la configuration et non dans le code : les fournisseurs changent leurs prix, et le modèle utilisé peut
 * changer sans toucher au code (ANTHROPIC_MODEL, GEMINI_MODEL). Un modèle absent de la liste n'a pas de prix :
 * le coût affiché est alors « inconnu », jamais un chiffre faux.
 *
 * @param models prix connus, un par modèle
 */
@ConfigurationProperties("app.ai.pricing")
public record AiPricing(List<ModelPrice> models) {

    public AiPricing {
        models = models == null ? List.of() : List.copyOf(models);
    }

    /** Prix du modèle demandé, s'il est configuré (comparaison exacte de l'identifiant). */
    public Optional<ModelPrice> priceOf(String model) {
        return models.stream().filter(price -> price.model().equals(model)).findFirst();
    }

    /**
     * @param model            identifiant exact du modèle (ex. claude-haiku-5-5)
     * @param inputPerMillion  prix d'un million de jetons d'entrée, en dollars
     * @param outputPerMillion prix d'un million de jetons de sortie (réflexion comprise), en dollars
     */
    public record ModelPrice(String model, BigDecimal inputPerMillion, BigDecimal outputPerMillion) {
    }
}
