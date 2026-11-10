package be.makerhub.user;

import static org.assertj.core.api.Assertions.assertThat;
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
 * Gestion des comptes : droits d'accès par rôle, création, validation,
 * et absence du hash du mot de passe dans les réponses.
 */
class UserIntegrationTest extends IntegrationTest {

    private static final String NEW_USER_JSON = """
            {"username": "nouveau", "password": "password123", "fullName": "Nouvel Utilisateur", "role": "MAGASINIER"}
            """;

    private static final String TOO_LONG_PASSWORD = "é".repeat(40);

    @Test
    void findAll_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/users"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void findAll_asMagasinier_returns403() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isForbidden());
    }

    @Test
    void findAll_asResponsable_returnsUsersWithoutPasswordHash() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);

        String body = mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username == 'magasinier')]").exists())
                .andExpect(jsonPath("$[?(@.username == 'responsable')]").exists())
                .andReturn().getResponse().getContentAsString();

        assertNoPasswordHash(body);
    }

    @Test
    void create_asResponsable_returns201ThenDuplicateReturns409() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);

        String body = mockMvc.perform(post("/api/users").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NEW_USER_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.username").value("nouveau"))
                .andReturn().getResponse().getContentAsString();
        assertNoPasswordHash(body);

        // Même nom d'utilisateur une seconde fois : conflit
        mockMvc.perform(post("/api/users").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NEW_USER_JSON))
                .andExpect(status().isConflict());
    }

    @Test
    void create_withInvalidData_returns400WithFieldErrors() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        String invalidUser = """
                {"username": "ab", "password": "short", "fullName": "", "role": null}
                """;

        mockMvc.perform(post("/api/users").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidUser))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.username").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists())
                .andExpect(jsonPath("$.fieldErrors.fullName").exists())
                .andExpect(jsonPath("$.fieldErrors.role").exists());
    }

    @Test
    void create_asMagasinier_returns403() throws Exception {
        String bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);

        mockMvc.perform(post("/api/users").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NEW_USER_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    void create_withPasswordOver72Bytes_returns400OnPasswordField() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        // 40 caractères mais 80 octets en UTF-8 : BCrypt refuserait ce mot de passe (erreur 500 sans validation)
        String userJson = """
                {"username": "accents", "password": "%s", "fullName": "Accents", "role": "MAGASINIER"}
                """.formatted(TOO_LONG_PASSWORD);

        mockMvc.perform(post("/api/users").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.password").exists());
    }

    @Test
    void update_withPasswordOver72Bytes_returns400OnPasswordField() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long magasinierId = idOf(MAGASINIER, MAGASINIER_PASSWORD);
        String updateJson = """
                {"fullName": "Marc", "role": "MAGASINIER", "password": "%s"}
                """.formatted(TOO_LONG_PASSWORD);

        mockMvc.perform(put("/api/users/" + magasinierId).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.password").exists());
    }

    @Test
    void update_ownRole_returns409() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long ownId = idOf(RESPONSABLE, RESPONSABLE_PASSWORD);

        mockMvc.perform(put("/api/users/" + ownId).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName": "Rita Responsable", "role": "MAGASINIER", "password": ""}
                                """))
                .andExpect(status().isConflict());
    }

    @Test
    void update_ownFullName_returns200() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);
        long ownId = idOf(RESPONSABLE, RESPONSABLE_PASSWORD);

        mockMvc.perform(put("/api/users/" + ownId).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName": "Rita Modifiée", "role": "RESPONSABLE", "password": null}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Rita Modifiée"));
    }

    @Test
    void update_withNonNumericId_returns400() throws Exception {
        String bearer = bearerTokenFor(RESPONSABLE, RESPONSABLE_PASSWORD);

        mockMvc.perform(put("/api/users/abc").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName": "X", "role": "MAGASINIER"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    /** Identifiant d'un compte, obtenu via /api/auth/me avec son propre jeton. */
    private long idOf(String username, String password) throws Exception {
        String body = mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(username, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    /** Ni le nom du champ, ni un hash BCrypt (qui commence par "$2") ne doivent apparaître. */
    private static void assertNoPasswordHash(String responseBody) {
        assertThat(responseBody).doesNotContain("password").doesNotContain("$2");
    }
}
