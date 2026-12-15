package be.makerhub.settings;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.settings.dto.AppSettingsRequest;
import be.makerhub.settings.dto.AppSettingsResponse;

/**
 * Paramètres de gestion : lecture pour tout utilisateur connecté, modification réservée au responsable
 * (voir SecurityConfig). Un changement s'applique immédiatement, sans redémarrage.
 */
@Tag(name = "Paramètres", description = """
        Paramètres de gestion réglables par le responsable, appliqués dès l'action suivante : \
        approvalThreshold = montant total (euros HT) au-delà duquel un bon doit être approuvé (0 à 1 000 000, \
        2 décimales) ; orderMarginDays = marge ajoutée au délai de livraison du produit pour le statut TO_ORDER (0 à 60 jours) ; \
        coverageDays = jours de consommation couverts par une commande après sa livraison (1 à 180 jours) ; \
        unusualConsumptionRatio = consommation récente au-delà de ce coefficient × la moyenne = situation \
        inhabituelle (1,10 à 5,00, 2 décimales) ; aiProvider = fournisseur d'IA (anthropic = Claude, google-genai = \
        Gemini) qui rédige les réponses de l'assistant et les rapports hebdomadaires, pour toute l'application. \
        Un bon déjà à approuver le reste si le seuil change.""")
@RestController
@RequestMapping("/api/settings")
public class AppSettingsController {

    private final AppSettingsService appSettingsService;

    public AppSettingsController(AppSettingsService appSettingsService) {
        this.appSettingsService = appSettingsService;
    }

    @Operation(summary = "Consulter les paramètres de gestion",
            description = "aiProvider = fournisseur d'IA EFFECTIF : celui choisi par le responsable s'il a une clé "
                    + "API, sinon le fournisseur par défaut de la configuration (AI_PROVIDER s'il a une clé, sinon le "
                    + "premier configuré) ; sans aucune clé et avec AI_PROVIDER inconnu, la valeur brute de "
                    + "AI_PROVIDER. updatedAt et updatedByName valent null tant que les valeurs d'origine n'ont "
                    + "jamais été modifiées ; updatedByName vaut aussi null si le compte de l'auteur a été supprimé.")
    @GetMapping
    public AppSettingsResponse find() {
        return appSettingsService.find();
    }

    @Operation(summary = "Modifier les paramètres de gestion (responsable uniquement)",
            description = "Tous les champs sont obligatoires. 400 avec fieldErrors si une valeur est absente ou hors "
                    + "bornes, ou si aiProvider est inconnu ou sans clé API sur le serveur (la valeur actuellement "
                    + "renvoyée par GET reste toujours acceptée) ; 403 pour un magasinier. Le fournisseur n'est "
                    + "vérifié qu'une fois les autres champs valides. Renvoie les paramètres enregistrés.")
    @PutMapping
    public AppSettingsResponse update(@Valid @RequestBody AppSettingsRequest request,
                                      @AuthenticationPrincipal UserDetails currentUser) {
        return appSettingsService.update(request, currentUser.getUsername());
    }
}
