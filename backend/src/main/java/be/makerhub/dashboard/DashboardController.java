package be.makerhub.dashboard;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.dashboard.dto.DashboardResponse;
import be.makerhub.security.SecurityRoles;

/**
 * Tableau de bord, en lecture seule, accessible à tout utilisateur connecté (magasinier et responsable).
 * Le rôle connecté est transmis au service : le nombre de notifications non lues ne compte que celles qu'il voit.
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
            description = "Compteurs (produits par statut de prévision, brouillons, bons à approuver, bons attendus, "
                    + "retards, notifications non lues visibles par le rôle connecté), produits urgents (statut "
                    + "différent de OK, les plus urgents d'abord, 10 au plus), bons en cours (validés ou partiellement "
                    + "reçus, par livraison prévue croissante) et bons en retard (les plus anciens d'abord).")
    @GetMapping
    public DashboardResponse getDashboard(@AuthenticationPrincipal UserDetails currentUser) {
        return dashboardService.getDashboard(SecurityRoles.roleOf(currentUser));
    }
}
