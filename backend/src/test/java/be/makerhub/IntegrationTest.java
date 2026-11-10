package be.makerhub;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Socle commun des tests d'intégration : application complète, MockMvc (requêtes HTTP simulées,
 * filtres de sécurité compris) et vraie base PostgreSQL avec les comptes de démo du seed.
 *
 * @Transactional : chaque test est annulé (rollback) à la fin, les données créées
 * ne restent donc pas en base et les tests ne dépendent pas de leur ordre d'exécution.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
public abstract class IntegrationTest {

    // Comptes créés par database/seed/R__demo_data.sql
    protected static final String MAGASINIER = "magasinier";
    protected static final String MAGASINIER_PASSWORD = "magasinier123";
    protected static final String RESPONSABLE = "responsable";
    protected static final String RESPONSABLE_PASSWORD = "responsable123";

    @Autowired
    protected MockMvc mockMvc;

    /** Se connecte via l'API et renvoie l'en-tête Authorization prêt à l'emploi. */
    protected String bearerTokenFor(String username, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(username, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.token");
        return "Bearer " + token;
    }

    /**
     * Identifiant d'un fournisseur du seed, retrouvé par son nom (les id générés ne sont pas fixes).
     * La comparaison se fait en Java plutôt qu'en insérant le nom dans l'expression JsonPath,
     * qui casserait dès qu'un nom contient une apostrophe.
     */
    protected long supplierIdByName(String bearer, String name) throws Exception {
        String body = mockMvc.perform(get("/api/suppliers").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> suppliers = JsonPath.read(body, "$");
        return suppliers.stream()
                .filter(supplier -> name.equals(supplier.get("name")))
                .map(supplier -> ((Number) supplier.get("id")).longValue())
                .findFirst()
                .orElseThrow(() -> new AssertionError("Fournisseur « " + name + " » absent de GET /api/suppliers"));
    }

    /** Identifiant d'un produit du seed, retrouvé par sa référence via la recherche. */
    protected long productIdBySku(String bearer, String sku) throws Exception {
        String body = mockMvc.perform(get("/api/products").param("search", sku).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> products = JsonPath.read(body, "$");
        return products.stream()
                .filter(product -> sku.equals(product.get("sku")))
                .map(product -> ((Number) product.get("id")).longValue())
                .findFirst()
                .orElseThrow(() -> new AssertionError("Produit « " + sku + " » absent de GET /api/products"));
    }

    protected static String loginJson(String username, String password) {
        return """
                {"username": "%s", "password": "%s"}
                """.formatted(username, password);
    }
}
