package be.makerhub.company;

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

import be.makerhub.company.dto.CompanyProfileRequest;
import be.makerhub.company.dto.CompanyProfileResponse;

/**
 * Fiche de l'entreprise : lecture pour tout utilisateur connecté, modification réservée au responsable
 * (voir SecurityConfig).
 */
@Tag(name = "Entreprise", description = """
        Fiche de l'entreprise cliente (celle qui commande ; Prévistock est le nom du logiciel) : nom et coordonnées \
        imprimés sur le PDF des bons de commande (bandeau et carte « Émetteur ») et rappelés dans les consignes de \
        l'assistant IA et du rapport hebdomadaire. Seul le nom est obligatoire ; une coordonnée non renseignée vaut \
        null. Un changement s'applique dès le PDF ou la question suivante.""")
@RestController
@RequestMapping("/api/company")
public class CompanyProfileController {

    private final CompanyProfileService companyProfileService;

    public CompanyProfileController(CompanyProfileService companyProfileService) {
        this.companyProfileService = companyProfileService;
    }

    @Operation(summary = "Consulter la fiche de l'entreprise",
            description = "needsSetup vaut true tant que le nom est encore le nom provisoire « Mon entreprise » : "
                    + "la fiche est à compléter par un responsable. updatedAt et updatedByName valent null tant que "
                    + "la fiche d'origine n'a jamais été modifiée ; updatedByName vaut aussi null si le compte de "
                    + "l'auteur a été supprimé.")
    @GetMapping
    public CompanyProfileResponse find() {
        return companyProfileService.find();
    }

    @Operation(summary = "Modifier la fiche de l'entreprise (responsable uniquement)",
            description = "Formulaire complet : la fiche est entièrement remplacée. name est obligatoire (120 "
                    + "caractères au plus) ; les autres champs sont facultatifs, une valeur absente, vide ou faite "
                    + "d'espaces est enregistrée comme null ; les espaces autour des valeurs sont retirés. 400 avec "
                    + "fieldErrors si le nom est vide, si une longueur est dépassée ou si l'e-mail n'est pas valide ; "
                    + "403 pour un magasinier. Renvoie la fiche enregistrée.")
    @PutMapping
    public CompanyProfileResponse update(@Valid @RequestBody CompanyProfileRequest request,
                                         @AuthenticationPrincipal UserDetails currentUser) {
        return companyProfileService.update(request, currentUser.getUsername());
    }
}
