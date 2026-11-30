package be.makerhub.supplier;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import be.makerhub.IntegrationTest;

/**
 * Fournisseurs : accès, données du seed, CRUD complet, validation et règles métier (doublon, suppression liée).
 */
class SupplierIntegrationTest extends IntegrationTest {

    private static final String NEW_SUPPLIER_JSON = """
            {"name": "Nouveau Fournisseur", "email": "", "phone": "", "leadTimeDays": 5}
            """;

    @Test
    void findAll_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/suppliers"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void findAll_asMagasinier_returnsSeedSuppliersSortedByName() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/suppliers").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                // Ordre vérifié sur toute la liste, pas seulement sur le premier élément
                .andExpect(jsonPath("$[*].name").value(contains(
                        "Atelier Fournitures", "ElectroComposants", "Filaments Benelux", "Matériaux Laser Wallonie",
                        "Visserie Express")))
                .andExpect(jsonPath("$[?(@.name == 'Visserie Express' && @.leadTimeDays == 2)]").exists())
                .andExpect(jsonPath("$[?(@.name == 'ElectroComposants' && @.leadTimeDays == 10)]").exists());
    }

    @Test
    void crud_createReadUpdateDelete() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        // Création : e-mail et téléphone vides deviennent null
        String body = mockMvc.perform(post("/api/suppliers").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NEW_SUPPLIER_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.email").isEmpty())
                .andExpect(jsonPath("$.phone").isEmpty())
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        mockMvc.perform(get("/api/suppliers/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Nouveau Fournisseur"));

        mockMvc.perform(put("/api/suppliers/" + id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Nouveau Fournisseur", "email": "info@nouveau.be", "phone": "0470 12 34 56", "leadTimeDays": 8}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("info@nouveau.be"))
                .andExpect(jsonPath("$.leadTimeDays").value(8));

        mockMvc.perform(delete("/api/suppliers/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/suppliers/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound());
    }

    @Test
    void create_withInvalidData_returns400WithFieldErrors() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);

        mockMvc.perform(post("/api/suppliers").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": " ", "email": "pas-un-email", "phone": null, "leadTimeDays": 400}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.fieldErrors.leadTimeDays").exists());
    }

    @Test
    void create_withExistingName_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(post("/api/suppliers").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Visserie Express", "leadTimeDays": 3}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Un fournisseur porte déjà ce nom"));
    }

    @Test
    void create_withExistingNameInOtherCaseAndWithSpaces_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(post("/api/suppliers").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "  VISSERIE express  ", "leadTimeDays": 3}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Un fournisseur porte déjà ce nom"));
    }

    @Test
    void update_toNameOfAnotherSupplier_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long id = supplierIdByName(bearer, "Atelier Fournitures");

        mockMvc.perform(put("/api/suppliers/" + id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Visserie Express", "leadTimeDays": 6}
                                """))
                .andExpect(status().isConflict());
    }

    @Test
    void delete_supplierWithProducts_returns409() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
        long id = supplierIdByName(bearer, "Filaments Benelux");

        mockMvc.perform(delete("/api/suppliers/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Ce fournisseur est encore lié à des produits"));
    }

    @Test
    void findById_withUnknownId_returns404() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/suppliers/999999").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }
}
