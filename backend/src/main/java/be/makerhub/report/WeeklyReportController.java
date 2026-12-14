package be.makerhub.report;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.common.PageResponse;
import be.makerhub.report.dto.WeeklyReportDetail;
import be.makerhub.report.dto.WeeklyReportSummary;

/**
 * Rapports hebdomadaires, accessibles à tout utilisateur connecté (magasinier et responsable).
 */
@Tag(name = "Rapports hebdomadaires", description = """
        Un rapport par semaine ISO (du lundi au dimanche), rédigé par l'IA à partir de chiffres calculés par Prévistock \
        (mouvements, bons validés, retards, ruptures, prévisions, commandes à passer) : le modèle ne calcule rien \
        et n'a accès à aucun outil. Généré automatiquement le lundi à 7 h (si l'IA est configurée et que le rapport \
        n'existe pas encore) ou à la demande.""")
@RestController
@RequestMapping("/api/weekly-reports")
public class WeeklyReportController {

    private final WeeklyReportService weeklyReportService;

    public WeeklyReportController(WeeklyReportService weeklyReportService) {
        this.weeklyReportService = weeklyReportService;
    }

    @Operation(summary = "Lister les rapports, la semaine la plus récente d'abord",
            description = "Une page négative est ramenée à 0, une taille hors bornes entre 1 et 100.")
    @GetMapping
    public PageResponse<WeeklyReportSummary> search(
            @Parameter(description = "Numéro de page, à partir de 0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Nombre de rapports par page (100 au maximum)")
            @RequestParam(defaultValue = "20") int size) {
        return weeklyReportService.search(page, size);
    }

    @Operation(summary = "Consulter un rapport et son texte (Markdown restreint)")
    @GetMapping("/{id}")
    public WeeklyReportDetail findById(@PathVariable Long id) {
        return weeklyReportService.findById(id);
    }

    // L'utilisateur connecté est l'auteur du rapport généré à la main
    @Operation(summary = "Générer le rapport de la dernière semaine complète (remplace le rapport existant)",
            description = "Peut durer jusqu'à 90 s. Erreurs : 503 IA non configurée (aucun rapport créé) ; 422 refus "
                    + "du modèle ; 502 erreur du fournisseur d'IA ; 504 échéance dépassée ; 409 génération simultanée "
                    + "de la même semaine.")
    @PostMapping("/generate")
    public WeeklyReportDetail generate(@AuthenticationPrincipal UserDetails currentUser) {
        return weeklyReportService.generate(GenerationMode.MANUAL, currentUser.getUsername());
    }
}
