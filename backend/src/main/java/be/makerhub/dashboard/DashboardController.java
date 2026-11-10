package be.makerhub.dashboard;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.dashboard.dto.DashboardResponse;

/**
 * Tableau de bord, en lecture seule, accessible à tout utilisateur connecté (magasinier et responsable).
 */
@Tag(name = "Tableau de bord", description = "Synthèse du stock, des bons de commande et des notifications")
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @Operation(summary = "Consulter le tableau de bord",
            description = "Compteurs (produits par statut de prévision, brouillons, bons attendus, retards, "
                    + "notifications non lues), produits urgents (statut différent de OK, les plus urgents d'abord, "
                    + "10 au plus), bons en cours (validés ou partiellement reçus, par livraison prévue croissante) "
                    + "et bons en retard (les plus anciens d'abord).")
    @GetMapping
    public DashboardResponse getDashboard() {
        return dashboardService.getDashboard();
    }
}
