package be.makerhub.company;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.company.dto.CompanyProfileRequest;
import be.makerhub.company.dto.CompanyProfileResponse;
import be.makerhub.user.UserService;

/**
 * Fiche de l'entreprise cliente : seule source de son nom et de ses coordonnées, imprimés sur le PDF des bons de
 * commande et rappelés dans les consignes de l'assistant IA et du rapport hebdomadaire.
 *
 * Pas de cache, comme AppSettingsService : chaque appel relit la ligne par sa clé primaire, un changement
 * s'applique donc dès le PDF ou la question suivante. Modification : dernière écriture gagnante (formulaire complet).
 *
 * Dépendances : uniquement UserService (auteur). Le PDF, l'assistant et le rapport dépendent de ce service,
 * jamais l'inverse : pas de cycle.
 */
@Service
@Transactional(readOnly = true)
public class CompanyProfileService {

    private static final Logger log = LoggerFactory.getLogger(CompanyProfileService.class);

    private final CompanyProfileRepository companyProfileRepository;
    private final UserService userService;
    private final Clock clock;

    public CompanyProfileService(CompanyProfileRepository companyProfileRepository, UserService userService,
                                 Clock clock) {
        this.companyProfileRepository = companyProfileRepository;
        this.userService = userService;
        this.clock = clock;
    }

    /** Nom et coordonnées actuels, pour le PDF des bons et les consignes de l'IA. */
    public CompanyIdentity current() {
        return getProfile().toIdentity();
    }

    /** Fiche pour l'API, avec l'auteur et la date de la dernière modification. */
    public CompanyProfileResponse find() {
        return CompanyProfileMapper.toResponse(getProfile());
    }

    /**
     * Remplace toute la fiche (route réservée au responsable, voir SecurityConfig) et enregistre l'auteur.
     * Les PDF générés ensuite portent le nouveau nom, y compris ceux des bons déjà validés : le PDF est recalculé
     * à chaque téléchargement, il n'est pas conservé.
     *
     * @param username utilisateur connecté, enregistré comme auteur de la modification
     */
    @Transactional
    public CompanyProfileResponse update(CompanyProfileRequest request, String username) {
        CompanyProfile profile = getProfile();
        profile.update(CompanyProfileMapper.toIdentity(request), userService.getByUsername(username), clock.instant());
        // Seul le nom est journalisé : les coordonnées n'apportent rien au diagnostic
        log.info("Fiche de l'entreprise modifiée par {} : nom « {} »", username, profile.getName());
        // Pas besoin de save() : l'entité est suivie par JPA et sera mise à jour à la fin de la transaction
        return CompanyProfileMapper.toResponse(profile);
    }

    /**
     * La ligne est créée par la migration V11 et la base interdit d'en ajouter une autre : son absence est une
     * erreur d'installation (base non migrée), pas une donnée introuvable à signaler à l'utilisateur.
     */
    private CompanyProfile getProfile() {
        return companyProfileRepository.findById(CompanyProfile.SINGLE_ROW_ID)
                .orElseThrow(() -> new IllegalStateException(
                        "Fiche de l'entreprise absente : la migration V11 (table company_profile) n'a pas été appliquée"));
    }
}
