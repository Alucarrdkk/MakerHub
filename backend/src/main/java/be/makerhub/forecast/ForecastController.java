package be.makerhub.forecast;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.forecast.dto.ForecastResponse;

/**
 * Prévision des ruptures, en lecture seule, accessible à tout utilisateur connecté (magasinier et responsable).
 */
@Tag(name = "Prévisions", description = """
        Prévision des ruptures, calculée à la demande à partir du stock et des sorties. \
        Consommation moyenne/jour = sorties des 30 derniers jours ÷ 30 ; consommation récente/jour = sorties \
        des 7 derniers jours ÷ 7 ; jours avant rupture = stock ÷ consommation moyenne (0 si stock = 0, \
        null si aucune consommation et stock > 0) ; date de rupture = aujourd'hui + jours avant rupture \
        (partie entière). Statut : OUT_OF_STOCK si stock = 0 ; CRITICAL si jours avant rupture < délai \
        de livraison du produit ; TO_ORDER si stock <= seuil minimum ou jours avant rupture <= délai + marge de commande \
        (bornes incluses) ; OK sinon. Situation inhabituelle : consommation récente > coefficient × consommation \
        moyenne, et consommation moyenne > 0. Marge de commande (orderMarginDays) et coefficient \
        (unusualConsumptionRatio) : réglables par le responsable (page Paramètres), valeurs en vigueur dans \
        /api/settings.""")
@RestController
@RequestMapping("/api/forecasts")
public class ForecastController {

    private final ForecastService forecastService;

    public ForecastController(ForecastService forecastService) {
        this.forecastService = forecastService;
    }

    @Operation(summary = "Lister les prévisions de tous les produits, les plus urgentes en premier",
            description = "Tri : statut (OUT_OF_STOCK, CRITICAL, TO_ORDER, OK), puis jours avant rupture "
                    + "croissants (sans rupture prévisible en dernier), puis nom.")
    @GetMapping
    public List<ForecastResponse> findAll() {
        return forecastService.findAll();
    }

    @Operation(summary = "Consulter la prévision d'un produit")
    @GetMapping("/{productId}")
    public ForecastResponse findByProductId(@PathVariable Long productId) {
        return forecastService.findByProductId(productId);
    }
}
