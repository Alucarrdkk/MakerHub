package be.makerhub.ai.usage;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.ai.usage.dto.AiUsageSummaryResponse;

/** Coût de l'IA, réservé au responsable (voir SecurityConfig) : c'est lui qui choisit le fournisseur et qui le paie. */
@Tag(name = "Coût de l'IA", description = "Suivi des appels à l'IA. La question et la réponse ne sont pas enregistrées.")
@RestController
@RequestMapping("/api/ai-usage")
public class AiUsageController {

    private final AiUsageService aiUsageService;

    public AiUsageController(AiUsageService aiUsageService) {
        this.aiUsageService = aiUsageService;
    }

    @Operation(summary = "Consulter le coût estimé de l'IA (responsable uniquement)",
            description = "Mois en cours, mois précédent et total depuis le premier appel enregistré, en dollars. "
                    + "unknownCostCallCount = appels dont le coût est inconnu (délai dépassé, échec, modèle sans "
                    + "prix) : ils ne sont pas compris dans les montants. 403 pour un magasinier.")
    @GetMapping("/summary")
    public AiUsageSummaryResponse summary() {
        return aiUsageService.summary();
    }
}
