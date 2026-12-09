package be.makerhub.company;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import be.makerhub.company.dto.CompanyProfileRequest;
import be.makerhub.company.dto.CompanyProfileResponse;
import be.makerhub.user.Role;
import be.makerhub.user.User;
import be.makerhub.user.UserService;

/**
 * Fiche de l'entreprise sans Spring ni base : la ligne unique est simulée (entité réelle), l'horloge est fixe.
 * Vérifie la lecture, le nettoyage des saisies (nom sans espaces autour, coordonnées vides → null), l'auteur et la
 * date de la modification, et l'indicateur needsSetup.
 */
class CompanyProfileServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:15:30.123456789Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final User RESPONSIBLE = new User("responsable", "hash", "Rita Responsable", Role.RESPONSABLE);

    private final CompanyProfileRepository repository = mock(CompanyProfileRepository.class);
    private final UserService userService = mock(UserService.class);
    private final CompanyProfileService service = new CompanyProfileService(repository, userService, CLOCK);

    private CompanyProfile profile;

    @BeforeEach
    void givenTheDemoProfile() {
        profile = new CompanyProfile();
        profile.update(CompanyTestData.DEMO_COMPANY, null, Instant.EPOCH);
        when(repository.findById(CompanyProfile.SINGLE_ROW_ID)).thenReturn(Optional.of(profile));
        when(userService.getByUsername("responsable")).thenReturn(RESPONSIBLE);
    }

    // ---------- Lecture ----------

    @Test
    void current_returnsTheIdentityOfTheProfile() {
        assertThat(service.current()).isEqualTo(CompanyTestData.DEMO_COMPANY);
    }

    @Test
    void find_returnsEveryFieldOfTheProfile() {
        CompanyProfileResponse response = service.find();

        assertThat(response.name()).isEqualTo("Atelier Dupont");
        assertThat(response.addressLine()).isEqualTo("Rue de l'Atelier 12");
        assertThat(response.postalCode()).isEqualTo("1000");
        assertThat(response.city()).isEqualTo("Bruxelles");
        assertThat(response.country()).isEqualTo("Belgique");
        assertThat(response.vatNumber()).isEqualTo("BE 0123.456.789");
        assertThat(response.email()).isEqualTo("magasin@atelier-dupont.example");
        assertThat(response.phone()).isEqualTo("+32 2 123 45 67");
        assertThat(response.needsSetup()).isFalse();
        assertThat(response.updatedByName()).isNull();
    }

    /** La ligne vient de la migration V11 : son absence est une erreur d'installation, pas un 404. */
    @Test
    void missingRow_isAnInstallationError() {
        when(repository.findById(CompanyProfile.SINGLE_ROW_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(service::current)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("V11");
    }

    // ---------- needsSetup ----------

    /** Nom provisoire de la migration : la fiche est à compléter. Tout autre nom : elle est faite. */
    @Test
    void needsSetup_isTrueOnlyWhileTheNameIsThePlaceholder() {
        service.update(request(CompanyProfile.PLACEHOLDER_NAME), "responsable");
        assertThat(service.find().needsSetup()).isTrue();

        service.update(request("Mon entreprise SRL"), "responsable");
        assertThat(service.find().needsSetup()).isFalse();
    }

    // ---------- Modification ----------

    /** Auteur et date enregistrés ; date tronquée à la microseconde, comme PostgreSQL la relira. */
    @Test
    void update_recordsTheAuthorAndTheDate() {
        CompanyProfileResponse response = service.update(request("Fablab de Namur"), "responsable");

        assertThat(response.name()).isEqualTo("Fablab de Namur");
        assertThat(response.updatedByName()).isEqualTo("Rita Responsable");
        assertThat(response.updatedAt()).isEqualTo(Instant.parse("2026-12-09T10:15:30.123456Z"));
        assertThat(profile.getUpdatedBy()).isSameAs(RESPONSIBLE);
    }

    @Test
    void update_stripsTheName() {
        service.update(request("  Fablab de Namur \t"), "responsable");

        assertThat(service.current().name()).isEqualTo("Fablab de Namur");
    }

    /**
     * Formulaire complet : une coordonnée vide, faite d'espaces ou absente devient null (« non renseignée »),
     * les autres sont débarrassées de leurs espaces autour.
     */
    @Test
    void update_turnsBlankDetailsIntoNullAndStripsTheOthers() {
        service.update(new CompanyProfileRequest("Fablab de Namur", "", "   ", null, " Belgique ", "\t",
                " contact@fablab.example ", ""), "responsable");

        assertThat(service.current()).isEqualTo(new CompanyIdentity("Fablab de Namur", null, null, null, "Belgique",
                null, "contact@fablab.example", null));
        CompanyProfileResponse response = service.find();
        assertThat(response.addressLine()).isNull();
        assertThat(response.vatNumber()).isNull();
        assertThat(response.phone()).isNull();
    }

    // ---------- Adresse imprimée ----------

    @Test
    void addressLines_keepOnlyTheFilledElements() {
        assertThat(CompanyTestData.DEMO_COMPANY.addressLines())
                .containsExactly("Rue de l'Atelier 12", "1000 Bruxelles", "Belgique");
        assertThat(new CompanyIdentity("A", null, null, "Namur", null, null, null, null).addressLines())
                .containsExactly("Namur");
        assertThat(new CompanyIdentity("A", null, "5000", null, "Belgique", null, null, null).addressLines())
                .containsExactly("5000", "Belgique");
        assertThat(new CompanyIdentity("A", null, null, null, null, null, null, null).addressLines()).isEmpty();
    }

    private static CompanyProfileRequest request(String name) {
        return new CompanyProfileRequest(name, "Rue de l'Atelier 12", "1000", "Bruxelles", "Belgique",
                "BE 0123.456.789", "magasin@atelier-dupont.example", "+32 2 123 45 67");
    }
}
