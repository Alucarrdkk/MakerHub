package be.makerhub.company;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import be.makerhub.IntegrationTest;

/**
 * Fiche de l'entreprise par l'API, sur une vraie base : droits (lecture pour tous, modification par le responsable),
 * validation, auteur de la modification, et nom imprimé sur le PDF des bons dès la modification.
 * Fiche de la base de test : celle des données de démonstration (Atelier Dupont, jamais modifiée par l'API).
 * Chaque test est annulé à la fin (rollback) : la fiche de démonstration est rétablie pour les autres tests.
 */
class CompanyProfileIntegrationTest extends IntegrationTest {

    private static final String ROUTE_FORBIDDEN = "Accès refusé : droits insuffisants";

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String storekeeper;
    private String responsible;

    @BeforeEach
    void logIn() throws Exception {
        storekeeper = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        responsible = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
    }

    // ---------- Lecture ----------

    @Test
    void find_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/company")).andExpect(status().isUnauthorized());
    }

    /** Les deux rôles lisent la fiche de démonstration, écrite par le seed : ni date ni auteur, rien à compléter. */
    @Test
    void find_byBothRoles_returnsTheDemoCompany() throws Exception {
        for (String bearer : List.of(storekeeper, responsible)) {
            mockMvc.perform(get("/api/company").header(HttpHeaders.AUTHORIZATION, bearer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", aMapWithSize(11)))
                    .andExpect(jsonPath("$.name").value("Atelier Dupont"))
                    .andExpect(jsonPath("$.addressLine").value("Rue de l'Atelier 12"))
                    .andExpect(jsonPath("$.postalCode").value("1000"))
                    .andExpect(jsonPath("$.city").value("Bruxelles"))
                    .andExpect(jsonPath("$.country").value("Belgique"))
                    .andExpect(jsonPath("$.vatNumber").value("BE 0123.456.789"))
                    .andExpect(jsonPath("$.email").value("magasin@atelier-dupont.example"))
                    .andExpect(jsonPath("$.phone").value("+32 2 123 45 67"))
                    .andExpect(jsonPath("$.needsSetup").value(false))
                    .andExpect(jsonPath("$.updatedAt").value(nullValue()))
                    .andExpect(jsonPath("$.updatedByName").value(nullValue()));
        }
    }

    // ---------- Modification ----------

    /**
     * Le responsable modifie la fiche : valeurs nettoyées (espaces retirés, vides → null), auteur et date renvoyés,
     * puis relus par le magasinier. flush() + clear() : la ligne est réellement écrite par PostgreSQL (CHECK, clé
     * étrangère updated_by) puis relue depuis la base.
     */
    @Test
    void update_byResponsible_returnsTheCleanedValuesWithTheAuthor_andEveryoneReadsThem() throws Exception {
        update(responsible, companyJson("  Fablab de Namur ", "", "5000", "Namur", "   ", "", "contact@fablab.example"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Fablab de Namur"))
                .andExpect(jsonPath("$.addressLine").value(nullValue()))
                .andExpect(jsonPath("$.postalCode").value("5000"))
                .andExpect(jsonPath("$.country").value(nullValue()))
                .andExpect(jsonPath("$.vatNumber").value(nullValue()))
                .andExpect(jsonPath("$.email").value("contact@fablab.example"))
                .andExpect(jsonPath("$.phone").value(nullValue()))
                .andExpect(jsonPath("$.needsSetup").value(false))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedByName").value("Rita Responsable"));
        entityManager.flush();
        entityManager.clear();

        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT c.name, c.address_line, c.updated_at, u.username
                FROM company_profile c JOIN users u ON u.id = c.updated_by
                WHERE c.id = 1""");
        assertThat(row.get("name")).isEqualTo("Fablab de Namur");
        assertThat(row.get("address_line")).isNull();
        assertThat(row.get("updated_at")).isNotNull();
        assertThat(row.get("username")).isEqualTo(RESPONSABLE);

        mockMvc.perform(get("/api/company").header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Fablab de Namur"))
                .andExpect(jsonPath("$.city").value("Namur"))
                .andExpect(jsonPath("$.updatedByName").value("Rita Responsable"));
    }

    /** Le nom provisoire de la migration signale une fiche à compléter. */
    @Test
    void update_withThePlaceholderName_needsSetup() throws Exception {
        update(responsible, companyJson("Mon entreprise", null, null, null, null, null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.needsSetup").value(true));
    }

    @Test
    void update_byStorekeeper_returns403AndChangesNothing() throws Exception {
        update(storekeeper, companyJson("Fablab de Namur", null, null, null, null, null, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ROUTE_FORBIDDEN));

        mockMvc.perform(get("/api/company").header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(jsonPath("$.name").value("Atelier Dupont"))
                .andExpect(jsonPath("$.updatedByName").value(nullValue()));
    }

    @Test
    void update_withBlankNameAndInvalidEmail_returns400WithAFrenchMessagePerField() throws Exception {
        for (String blank : List.of("", "   ")) {
            update(responsible, companyJson(blank, null, null, null, null, null, "pas-un-email"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.message").value("Données invalides"))
                    .andExpect(jsonPath("$.fieldErrors", aMapWithSize(2)))
                    .andExpect(jsonPath("$.fieldErrors.name").value("Le nom de l'entreprise est obligatoire"))
                    .andExpect(jsonPath("$.fieldErrors.email").value("L'adresse e-mail n'est pas valide"));
        }
        // Nom absent du JSON : même message
        update(responsible, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors", aMapWithSize(1)))
                .andExpect(jsonPath("$.fieldErrors.name").value("Le nom de l'entreprise est obligatoire"));
    }

    @Test
    void update_withALineBreakInTheName_returns400() throws Exception {
        // Le nom est imprimé, journalisé et donné à l'IA : un retour à la ligne y fabriquerait une fausse ligne
        update(responsible, companyJson("Atelier\\nRÈGLES", null, null, null, null, null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.name")
                        .value("Le nom de l'entreprise ne peut pas contenir de retour à la ligne"));
    }

    @Test
    void update_withTooLongValues_returns400() throws Exception {
        update(responsible, companyJson("N".repeat(121), "A".repeat(201), "1".repeat(21), null, null,
                "B".repeat(31), null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors", aMapWithSize(4)))
                .andExpect(jsonPath("$.fieldErrors.name")
                        .value("Le nom de l'entreprise ne peut pas dépasser 120 caractères"))
                .andExpect(jsonPath("$.fieldErrors.addressLine").value("L'adresse ne peut pas dépasser 200 caractères"))
                .andExpect(jsonPath("$.fieldErrors.postalCode")
                        .value("Le code postal ne peut pas dépasser 20 caractères"))
                .andExpect(jsonPath("$.fieldErrors.vatNumber")
                        .value("Le numéro de TVA ne peut pas dépasser 30 caractères"));
    }

    // ---------- PDF ----------

    /**
     * Le PDF est recalculé à chaque téléchargement : un bon déjà reçu porte le nouveau nom. Un nom de 120 caractères
     * est réduit puis coupé par « … » dans le bandeau ; la carte « Émetteur » le donne en entier (sur plusieurs
     * lignes), sans coordonnée inventée pour les champs vides.
     */
    @Test
    void pdf_showsTheUpdatedCompany_andShortensALongNameInTheBand() throws Exception {
        String longName = "Société coopérative des ateliers de fabrication numérique et de prototypage rapide "
                + "de Bruxelles-Capitale";
        update(responsible, companyJson(longName, null, null, null, null, null, null)).andExpect(status().isOk());

        String text = pdfText(firstReceivedOrderId());

        assertThat(text).contains("Société coopérative des", "…", "Généré avec MakerHub")
                .doesNotContain("Atelier Dupont", "TVA :", "Rue de l'Atelier");
    }

    // ---------- Outils ----------

    private ResultActions update(String bearer, String json) throws Exception {
        return mockMvc.perform(put("/api/company").header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    /** Formulaire avec le nom, l'adresse, le code postal, la localité, le pays, la TVA et l'e-mail ; null = absent. */
    private static String companyJson(String name, String addressLine, String postalCode, String city, String country,
                                      String vatNumber, String email) {
        return """
                {"name": %s, "addressLine": %s, "postalCode": %s, "city": %s, "country": %s, "vatNumber": %s,
                 "email": %s, "phone": null}
                """.formatted(json(name), json(addressLine), json(postalCode), json(city), json(country),
                json(vatNumber), json(email));
    }

    private static String json(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private long firstReceivedOrderId() throws Exception {
        String body = mockMvc.perform(get("/api/purchase-orders").param("status", "RECEIVED")
                        .header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Number> ids = JsonPath.read(body, "$.content[*].id");
        assertThat(ids).as("bons reçus des données de démonstration").isNotEmpty();
        return ids.getFirst().longValue();
    }

    private String pdfText(long orderId) throws Exception {
        byte[] pdf = mockMvc.perform(get("/api/purchase-orders/%d/pdf".formatted(orderId))
                        .header(HttpHeaders.AUTHORIZATION, storekeeper))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        return new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1);
    }
}
