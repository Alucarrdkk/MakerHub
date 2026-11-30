package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.IntegrationTest;
import be.makerhub.common.PageResponse;
import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Liste paginée des bons de commande (GET /api/purchase-orders) sur les bons du seed (plusieurs centaines,
 * sur trois ans) : pagination, ordre, bornes, filtres statut et recherche, totaux des lignes,
 * et nombre de requêtes SQL indépendant de la taille de la page.
 *
 * Les résultats attendus sont relus directement en base (JdbcTemplate) : les tests ne dépendent donc pas
 * du nombre exact de bons générés par le seed.
 */
class PurchaseOrderListIntegrationTest extends IntegrationTest {

    private static final String URL = "/api/purchase-orders";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    private String bearer;

    @BeforeEach
    void logIn() throws Exception {
        bearer = bearerTokenFor(MAGASINIER, MAGASINIER_PASSWORD);
    }

    @Test
    void list_withoutToken_returns401() throws Exception {
        mockMvc.perform(get(URL).param("page", "0").param("size", "20").param("search", "BC"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void list_byDefault_returnsFirstPageOf20WithConsistentTotals() throws Exception {
        long total = countInDatabase("select count(*) from purchase_orders");
        assertThat(total).isGreaterThan(20);

        String page = getJson(list());

        assertThat(JsonPath.<List<Object>>read(page, "$.content")).hasSize(20);
        assertThat(JsonPath.<Integer>read(page, "$.page")).isZero();
        assertThat(JsonPath.<Integer>read(page, "$.size")).isEqualTo(20);
        assertThat(totalElements(page)).isEqualTo(total);
        assertThat(JsonPath.<Integer>read(page, "$.totalPages")).isEqualTo((int) Math.ceilDiv(total, 20));
    }

    /** Ordre attendu relu en base : date de création décroissante, puis id décroissant. */
    @Test
    void list_isNewestFirst_withIdAsTieBreaker() throws Exception {
        List<Long> expected = jdbcTemplate.queryForList(
                "select id from purchase_orders order by created_at desc, id desc limit 50", Long.class);

        assertThat(idsOf(getJson(list().param("size", "50")))).isEqualTo(expected);
    }

    @Test
    void consecutivePages_haveNoDuplicateNorGap() throws Exception {
        List<Long> firstPage = idsOf(getJson(list().param("page", "0").param("size", "15")));
        List<Long> secondPage = idsOf(getJson(list().param("page", "1").param("size", "15")));
        List<Long> bothAtOnce = idsOf(getJson(list().param("page", "0").param("size", "30")));

        List<Long> concatenated = new ArrayList<>(firstPage);
        concatenated.addAll(secondPage);
        assertThat(concatenated).hasSize(30).doesNotHaveDuplicates().isEqualTo(bothAtOnce);
    }

    @Test
    void outOfRangePageAndSize_areClamped() throws Exception {
        mockMvc.perform(list().param("size", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.content", hasSize(100)));
        mockMvc.perform(list().param("size", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.content", hasSize(1)));
        mockMvc.perform(list().param("page", "-3").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.content", hasSize(5)));
    }

    @Test
    void statusFilter_keepsOnlyThatStatus() throws Exception {
        long received = countInDatabase("select count(*) from purchase_orders where status = 'RECEIVED'");

        String page = getJson(list().param("status", "RECEIVED").param("size", "100"));

        assertThat(totalElements(page)).isEqualTo(received).isPositive();
        assertThat(JsonPath.<List<String>>read(page, "$.content[*].status")).containsOnly("RECEIVED");
    }

    @Test
    void unknownStatus_returns400() throws Exception {
        mockMvc.perform(list().param("status", "UNKNOWN")).andExpect(status().isBadRequest());
    }

    /** Une référence complète, tapée en minuscules et entourée d'espaces, retrouve son bon (et lui seul). */
    @Test
    void search_onReference_isCaseInsensitiveAndTrimmed() throws Exception {
        Map<String, Object> oldest = jdbcTemplate.queryForMap(
                "select id, reference from purchase_orders order by created_at, id limit 1");
        String reference = (String) oldest.get("reference");

        String page = getJson(list().param("search", "  " + reference.toLowerCase() + "  "));

        assertThat(totalElements(page)).isOne();
        assertThat(idsOf(page)).containsExactly(((Number) oldest.get("id")).longValue());
    }

    /** Partie d'un nom de fournisseur, dans une autre casse : tous ses bons, et seulement les siens. */
    @Test
    void search_onSupplierName_isCaseInsensitive() throws Exception {
        long expected = countInDatabase("""
                select count(*) from purchase_orders o join suppliers s on s.id = o.supplier_id
                where s.name = 'ElectroComposants'
                """);

        String page = getJson(list().param("search", "eLeCtRoCoMp").param("size", "100"));

        assertThat(totalElements(page)).isEqualTo(expected).isPositive();
        assertThat(JsonPath.<List<String>>read(page, "$.content[*].supplierName")).containsOnly("ElectroComposants");
    }

    @Test
    void search_combinedWithStatus_appliesBothFilters() throws Exception {
        long expected = countInDatabase("""
                select count(*) from purchase_orders o join suppliers s on s.id = o.supplier_id
                where s.name = 'ElectroComposants' and o.status = 'VALIDATED'
                """);

        mockMvc.perform(list().param("status", "VALIDATED").param("search", "electro"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(expected))
                .andExpect(jsonPath("$.content", hasSize((int) expected)))
                .andExpect(jsonPath("$.content[*].status").value(everyItem(is("VALIDATED"))))
                .andExpect(jsonPath("$.content[*].supplierName").value(everyItem(is("ElectroComposants"))));
        assertThat(expected).isPositive();
    }

    @Test
    void blankSearch_doesNotFilter() throws Exception {
        long total = countInDatabase("select count(*) from purchase_orders");

        assertThat(totalElements(getJson(list().param("search", "   ")))).isEqualTo(total);
    }

    /** % et _ sont cherchés tels quels (échappés), et non interprétés comme des jokers du LIKE. */
    @Test
    void search_treatsLikeWildcardsLiterally() throws Exception {
        assertThat(totalElements(getJson(list().param("search", "%")))).isZero();
        assertThat(totalElements(getJson(list().param("search", "_")))).isZero();
    }

    /**
     * Un antislash seul, caractère d'échappement du LIKE, est lui aussi cherché tel quel : non doublé,
     * il laisserait un motif terminé par un échappement incomplet, refusé par PostgreSQL (erreur 500).
     */
    @Test
    void search_withBackslash_isSearchedLiterally() throws Exception {
        assertThat(totalElements(getJson(list().param("search", "\\")))).isZero();
    }

    /** Nombre de lignes et montant de chaque bon de la page, comparés au calcul fait en base. */
    @Test
    void lineCountAndTotalAmount_matchTheLinesInDatabase() throws Exception {
        List<Map<String, Object>> orders = JsonPath.read(getJson(list().param("size", "100")), "$.content");

        for (Map<String, Object> order : orders) {
            Map<String, Object> expected = jdbcTemplate.queryForMap("""
                    select count(*) as line_count, coalesce(sum(unit_price * quantity_ordered), 0) as total
                    from purchase_order_lines where purchase_order_id = ?
                    """, ((Number) order.get("id")).longValue());
            assertThat(((Number) order.get("lineCount")).longValue())
                    .as("lineCount du bon %s", order.get("reference"))
                    .isEqualTo(((Number) expected.get("line_count")).longValue());
            assertThat(new BigDecimal(order.get("totalAmount").toString()))
                    .as("totalAmount du bon %s", order.get("reference"))
                    .isEqualByComparingTo((BigDecimal) expected.get("total"));
        }
    }

    /** Bon connu du seed : ElectroComposants, validé, 10 ESP32 à 7,90 € (une ligne, 79,00 €). */
    @Test
    void knownSeedOrder_hasExactLineCountAndTotal() throws Exception {
        mockMvc.perform(list().param("status", "VALIDATED").param("search", "ElectroComposants"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].lineCount").value(1))
                .andExpect(jsonPath("$.content[0].totalAmount").value(79.0));
    }

    /** Un brouillon vide (aucune ligne, donc absent de la requête agrégée) : 0 ligne, 0 €. */
    @Test
    void emptyDraft_hasZeroLinesAndZeroAmount() throws Exception {
        long supplierId = supplierIdByName(bearer, "Atelier Fournitures");
        String created = mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\": %d}".formatted(supplierId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String reference = JsonPath.read(created, "$.reference");

        mockMvc.perform(list().param("search", reference))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].lineCount").value(0))
                .andExpect(jsonPath("$.content[0].totalAmount").value(0.0));
    }

    /**
     * Pas de N+1 : exactement 3 requêtes SQL pour une page de 5 comme pour une page de 100 bons
     * (la page avec les fournisseurs, le comptage, les totaux des lignes), et AUCUNE collection de
     * lignes chargée : remettre "lines" dans l'@EntityGraph de la liste ferait échouer ce test, même si
     * Hibernate 7 parvient alors à paginer en SQL (sous-requête) sans requête supplémentaire.
     *
     * Le service est appelé directement, sans passer par HTTP : on ne compte que la liste, pas la
     * relecture de l'utilisateur par le filtre de sécurité. HORS transaction de test : le service ouvre
     * sa propre transaction et un contexte de persistance vide, comme en production ; rien n'est
     * donc lu depuis une session déjà remplie par un autre appel. Lecture seule : rien n'est écrit.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void list_runsThreeQueriesWithoutLoadingLines_whateverThePageSize() {
        assertListRunsThreeQueriesWithoutLoadingLines(5);
        assertListRunsThreeQueriesWithoutLoadingLines(100);
    }

    // ---------- Outils ----------

    private MockHttpServletRequestBuilder list() {
        return get(URL).header(HttpHeaders.AUTHORIZATION, bearer);
    }

    private String getJson(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private long countInDatabase(String sql) {
        return jdbcTemplate.queryForObject(sql, Long.class);
    }

    private static long totalElements(String page) {
        return ((Number) JsonPath.read(page, "$.totalElements")).longValue();
    }

    private static List<Long> idsOf(String page) {
        List<Number> ids = JsonPath.read(page, "$.content[*].id");
        return ids.stream().map(Number::longValue).toList();
    }

    /**
     * Mesure une lecture de liste avec les statistiques d'Hibernate, activées seulement le temps de la
     * mesure (elles sont désactivées par défaut) : instructions SQL préparées et collections chargées.
     */
    private void assertListRunsThreeQueriesWithoutLoadingLines(int pageSize) {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            PageResponse<PurchaseOrderSummary> page = purchaseOrderService.search(null, null, 0, pageSize);
            // Page pleine : le comptage est bien exécuté (Spring Data le saute pour une page incomplète)
            assertThat(page.content()).hasSize(pageSize);
            assertThat(statistics.getPrepareStatementCount())
                    .as("requêtes SQL pour une page de %d bons", pageSize).isEqualTo(3);
            assertThat(statistics.getCollectionLoadCount())
                    .as("collections de lignes chargées pour une page de %d bons", pageSize).isZero();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }
}
