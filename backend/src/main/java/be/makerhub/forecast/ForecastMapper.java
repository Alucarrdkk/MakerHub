package be.makerhub.forecast;

import java.math.BigDecimal;
import java.math.RoundingMode;

import be.makerhub.forecast.dto.ForecastResponse;
import be.makerhub.product.Product;

/**
 * Assemble le produit et sa prévision en DTO, écrit à la main pour rester simple à lire.
 * C'est le seul endroit où les nombres sont arrondis (consommations au centième au plus proche,
 * jours au dixième vers le bas) : les calculs et comparaisons utilisent
 * les valeurs exactes, l'arrondi ne sert qu'à l'affichage.
 * Lit le fournisseur : il doit être chargé avec le produit (@EntityGraph) ou dans une transaction.
 */
public final class ForecastMapper {

    private ForecastMapper() {
    }

    public static ForecastResponse toResponse(ProductForecast productForecast) {
        Product product = productForecast.product();
        Forecast forecast = productForecast.forecast();
        return new ForecastResponse(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getUnit(),
                product.getCurrentStock(),
                product.getMinThreshold(),
                product.getSupplier().getName(),
                product.getSupplier().getLeadTimeDays(),
                round(forecast.averageDailyConsumption(), 2),
                round(forecast.recentDailyConsumption(), 2),
                forecast.daysUntilStockout() == null ? null : roundDown(forecast.daysUntilStockout(), 1),
                forecast.estimatedStockoutDate(),
                forecast.status(),
                forecast.unusualConsumption());
    }

    // BigDecimal.valueOf + HALF_UP : arrondi « scolaire » (0,465 → 0,47), sans les surprises du binaire
    private static double round(double value, int decimals) {
        return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).doubleValue();
    }

    /**
     * Les jours avant rupture sont arrondis vers le BAS, et non au plus proche : la date de rupture utilise
     * la partie entière de la valeur exacte, et l'écran doit rester cohérent avec elle. Avec un arrondi
     * au plus proche, 4,96 jours deviendraient « 5,0 jours » alors que la date est aujourd'hui + 4.
     * Vers le bas (4,9), la partie entière affichée est toujours celle de la valeur exacte.
     */
    private static double roundDown(double value, int decimals) {
        return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.FLOOR).doubleValue();
    }
}
