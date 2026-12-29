package fr.alex_app.mcp.judilibre.local;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import fr.alex_app.mcp.search.SearchIndexer;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JUDILIBRE contract served from the local copy (plan phase B3), on 24 real decisions (cc, ca, tj, tcom,
 * cph) and the real taxonomy, indexed by SearchIndexer into Elasticsearch 9.5.8: every answer valid against
 * openapi/judilibre.json, and the behaviours the live API shows.
 */
@Testcontainers
class LocalJudilibreSourceIntegrationTest {

    @Container
    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:19.0-alpine");

    @Container
    @SuppressWarnings("resource")
    static final GenericContainer<?> ES = new GenericContainer<>("docker.elastic.co/elasticsearch/elasticsearch:9.5.8")
            .withEnv("discovery.type", "single-node")
            .withEnv("xpack.security.enabled", "false")
            .withEnv("xpack.ml.enabled", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
            .withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow").forPort(9200)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    static final String COLS = "id, jurisdiction, location, chamber, formation, type, solution, solution_alt, "
            + "publication, themes, number, numbers, ecli, portalis, nac, source, decision_date, update_date, "
            + "update_datetime, particular_interest, partial, to_be_deleted, file_types, summary, text, doc";
    /**
     * Where the live API departs from its own schema, and the copy does the same: solution absent (cph), nac,
     * portalis, ecli, forward… null (the stored answers of JUDILIBRE, see judilibre-decision.json).
     */
    static final OpenApiContract CONTRACT = new OpenApiContract(Set.of("solution", "nac", "portalis", "ecli",
            "forward", "formation", "contested", "summary", "location", "chamber", "type", "titlesAndSummaries"));
    static final JsonMapper M = JsonMapper.builder().build();
    static LocalJudilibreSource local;
    static JdbcTemplate db;

    @BeforeAll
    static void setUp() throws Exception {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(PG.getJdbcUrl());
        ds.setCurrentSchema(fr.alex_app.mcp.Schemas.SEARCH_PATH);
        ds.setUser(PG.getUsername());
        ds.setPassword(PG.getPassword());
        fr.alex_app.mcp.Schemas.flyway(ds).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        db = jdbc;
        for (String line : Files.readAllLines(Path.of("src/test/resources/judilibre/decisions-sample.ndjson"))) {
            jdbc.update("INSERT INTO alex_mcp_judilibre.decision (" + COLS + ") SELECT " + COLS
                    + " FROM jsonb_populate_record(NULL::alex_mcp_judilibre.decision, ?::jsonb)", line);
        }
        for (String line : Files.readAllLines(Path.of("src/test/resources/judilibre/taxonomy-sample.ndjson"))) {
            jdbc.update("INSERT INTO alex_mcp_judilibre.taxonomy SELECT * FROM jsonb_populate_record(NULL::alex_mcp_judilibre.taxonomy, ?::jsonb)",
                    line);
        }
        ElasticsearchClient es = ElasticsearchClient.of(b -> b.host("http://" + ES.getHost() + ":" + ES.getMappedPort(9200)));
        new SearchIndexer(es, jdbc, M, "t", true).sync();
        es.indices().refresh(r -> r.index("t_judilibre"));
        local = new LocalJudilibreSource(es, jdbc, M, "t", Clock.systemUTC());
    }

    static Map<String, Object> q(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    static List<String> ids(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.path("results").forEach(r -> out.add(r.path("id").asString()));
        return out;
    }

    @Test
    void rechercheTexteConformeAuContrat() {
        JsonNode page = local.get("/search", q("query", "vie privée"));

        assertThat(CONTRACT.check(page, "searchPage")).isEmpty();
        assertThat(ids(page)).contains("6ab4d73bc27382d0992e9286", "6b192dd16c2e177812c63ca1");
        assertThat(page.path("results")).allSatisfy(r -> assertThat(r.path("jurisdiction").asString()).isEqualTo("cc"));
        assertThat(page.path("results").get(0).path("score").asDouble()).isEqualTo(1.0);
        assertThat(page.path("results").get(0).path("highlights").has("text")).isTrue();
        assertThat(page.path("results").get(0).path("highlights").path("text").get(0).asString()).contains("<em>");
        assertThat(page.path("relaxed").asBoolean()).isFalse();
        assertThat(page.path("previous_page").isNull()).isTrue();
    }

    @Test
    void visaNumeroEtExact() {
        JsonNode visa = local.get("/search", q("query", "code de procedure civile", "field", List.of("visa")));
        assertThat(ids(visa)).contains("6ad099957a102021375f4906");
        assertThat(visa.path("results").get(0).path("highlights").has("visa")).isTrue();
        // v4: the visa is not stemmed, like JUDILIBRE's: « article » does not find a visa saying « Articles »
        JsonNode article = local.get("/search", q("query", "article code civil", "field", List.of("visa"), "operator", "exact"));
        assertThat(ids(article)).contains("6ad099957a102021375f4906").doesNotContain("6ab4d73bc27382d0992e9286");
        assertThat(ids(local.get("/search", q("query", "articles code civil", "field", List.of("visa"), "operator", "exact"))))
                .contains("6ab4d73bc27382d0992e9286");

        assertThat(ids(local.get("/search", q("query", "25-15.512")))).containsExactly("6ab4d73bc27382d0992e9286");
        assertThat(ids(local.get("/search", q("query", "2515512")))).containsExactly("6ab4d73bc27382d0992e9286");
        assertThat(ids(local.get("/search", q("query", "26/02610", "jurisdiction", List.of("ca")))))
                .containsExactly("6b1ba4716c2e177812e61188");

        // v3: the phrase on the whole text (text_exact), accents kept like JUDILIBRE, highlighted in the zones
        JsonNode exact = local.get("/search", q("query", "vie privée", "operator", "exact"));
        assertThat(ids(exact)).contains("6ab4d73bc27382d0992e9286", "6b192dd16c2e177812c63ca1");
        assertThat(exact.path("results").get(0).path("highlights").path("text").get(0).asString())
                .containsIgnoringCase("<em>vie privée</em>");
        assertThat(ids(local.get("/search", q("query", "vie privee", "operator", "exact"))))
                .as("the unaccented spelling is another phrase").doesNotContain("6ab4d73bc27382d0992e9286");

        JsonNode none = local.get("/search", q("query", "expression vie privée liberté zzzz", "operator", "exact"));
        assertThat(none.path("total").asLong()).isZero();
        assertThat(none.path("relaxed").asBoolean()).isTrue();
    }

    @Test
    void filtresTriParDatePaginationEtLibelles() {
        JsonNode onlyFilters = local.get("/search", q("jurisdiction", List.of("ca"), "sort", "date", "order", "desc"));
        assertThat(onlyFilters.path("total").asLong()).as("no text: nothing, like JUDILIBRE").isZero();
        assertThat(onlyFilters.path("relaxed").asBoolean()).isFalse();
        assertThat(CONTRACT.check(onlyFilters, "searchPage")).isEmpty();

        JsonNode ca = local.get("/search", q("query", "appel", "jurisdiction", List.of("ca"), "sort", "date", "order", "desc"));
        assertThat(CONTRACT.check(ca, "searchPage")).isEmpty();
        assertThat(ids(ca)).containsExactly("6b2104296c2e177812175abd", "6b2104236c2e177812175a3e",
                "6b21042d6c2e177812175afb", "6b1ba4716c2e177812e61188");   // 14, 13 (douai), 12 (lyon), 10 Dec.

        JsonNode p0 = local.get("/search", q("query", "conseil", "jurisdiction", List.of("cph"), "page_size", 2));
        assertThat(p0.path("total").asLong()).isEqualTo(4);
        assertThat(p0.path("next_page").asString()).isEqualTo("query=conseil&jurisdiction=cph&page_size=2&page=1");
        JsonNode p1 = local.get("/search", q("query", "conseil", "jurisdiction", List.of("cph"), "page_size", 2, "page", 1));
        assertThat(p1.path("next_page").isNull()).isTrue();
        assertThat(p1.path("previous_page").asString()).isEqualTo("query=conseil&jurisdiction=cph&page_size=2&page=0");
        assertThat(CONTRACT.check(p1, "searchPage")).isEmpty();
        assertThat(p1.path("results").get(0).path("publication").isArray()).isTrue();

        JsonNode resolved = local.get("/search", q("query", "25-15.512", "resolve_references", "true"));
        JsonNode r = resolved.path("results").get(0);
        assertThat(r.path("jurisdiction").asString()).isEqualTo("Cour de cassation");
        assertThat(r.path("chamber").asString()).isEqualTo("Première chambre civile");
        assertThat(r.path("publication").get(0).asString()).isEqualTo("Publié au Bulletin");

        assertThatThrownBy(() -> local.get("/search", q("page_size", 51)))
                .isInstanceOfSatisfying(LocalJudilibreSource.LocalError.class, e -> assertThat(e.status()).isEqualTo(400));
    }

    @Test
    void andSansResultatAssoupliEnOrCommeJudilibre() throws Exception {
        // v4: « zzzz » is in no decision; JUDILIBRE answers the same request with OR, relaxed
        Map<String, Object> query = q("query", "vie privée zzzz", "operator", "and");
        JsonNode page = local.get("/search", query);
        assertThat(page.path("relaxed").asBoolean()).isTrue();
        assertThat(page.path("total").asLong()).isPositive();
        assertThat(ids(page)).contains("6ab4d73bc27382d0992e9286", "6b192dd16c2e177812c63ca1");
        assertThat(page.path("query").path("operator").asString()).as("the request as asked is echoed").isEqualTo("and");
        assertThat(page.path("results").get(0).path("highlights").path("text").get(0).asString()).contains("<em>");
        assertThat(local.searchIds(query).ids()).as("the shadow compares the relaxed ids").isEqualTo(ids(page));
        // found with AND: not relaxed
        assertThat(local.get("/search", q("query", "vie privée", "operator", "and")).path("relaxed").asBoolean()).isFalse();
    }

    @Test
    void searchIdsEgalAuxIdsDeLaPage() throws Exception {
        Map<String, Object> query = q("query", "vie privée", "page_size", 5);
        LocalJudilibreSource.Ids light = local.searchIds(query);
        assertThat(light.ids()).isEqualTo(ids(local.get("/search", query)));
        assertThat(light.category()).isEqualTo("texte");
    }

    @Test
    void decision() {
        JsonNode d = local.get("/decision", q("id", "6ab4d73bc27382d0992e9286"));
        assertThat(CONTRACT.check(d, "decisionFull")).isEmpty();
        assertThat(d.path("text").asString()).isNotEmpty();
        assertThat(d.has("update_datetime")).isFalse();
        assertThat(d.path("zones").has("motivations")).isTrue();
        assertThat(local.get("/decision", q("id", "6ab4d73bc27382d0992e9286", "resolve_references", true))
                .path("solution").asString()).doesNotContain("_").isNotEqualTo(d.path("solution").asString());
        assertThatThrownBy(() -> local.get("/decision", q("id", "000000000000000000000000")))
                .isInstanceOfSatisfying(LocalJudilibreSource.LocalError.class, e -> assertThat(e.status()).isEqualTo(404));
        assertThat(local.updateDate("6ab4d73bc27382d0992e9286")).isNotEmpty();
        assertThat(local.updateDate("000000000000000000000000")).isNull();
    }

    @Test
    void taxonomie() {
        JsonNode root = local.get("/taxonomy", q());
        assertThat(root.path("result").get(0).asString()).isEqualTo("cc");
        assertThat(root.path("result").toString()).contains("\"all\"", "\"chamber\"");
        JsonNode chambers = local.get("/taxonomy", q("id", "chamber", "context_value", "cc"));
        assertThat(CONTRACT.check(chambers, "taxonResult")).isEmpty();
        assertThat(chambers.path("result").path("civ1").asString()).isEqualTo("Première chambre civile");
        assertThat(local.get("/taxonomy", q("id", "jurisdiction", "key", "cc")).toString())
                .isEqualTo("{\"id\":\"jurisdiction\",\"key\":\"cc\",\"context_value\":\"cc\",\"result\":{\"value\":\"Cour de cassation\"}}");
        assertThat(local.get("/taxonomy", q("id", "type", "value", "Arrêt")).path("result").path("key").asString())
                .isEqualTo("arret");
        assertThatThrownBy(() -> local.get("/taxonomy", q("id", "nope")))
                .isInstanceOf(LocalJudilibreSource.LocalError.class);
    }

    @Test
    void outilsMcpSurLaCopieLocale() throws Exception {
        fr.alex_app.mcp.mcp.JudilibreTools tools = new fr.alex_app.mcp.mcp.JudilibreTools(M, local);
        Map<String, fr.alex_app.mcp.mcp.Tool> byName = new LinkedHashMap<>();
        tools.tools().forEach(t -> byName.put(t.name(), t));

        String found = byName.get("judilibre_rechercher").run(M.readTree("{\"recherche\":\"vie privée\"}"));
        assertThat(found).contains("6ab4d73bc27382d0992e9286").contains("25-15.512");
        String number = byName.get("judilibre_rechercher").run(M.readTree("{\"recherche\":\"25-15.512\"}"));
        assertThat(number).contains("6ab4d73bc27382d0992e9286");
        String question = byName.get("jurisprudence_question").run(M.readTree("{\"question\":\"vie privée\"}"));
        assertThat(question).contains("6ab4d73bc27382d0992e9286");
        String decision = byName.get("judilibre_decision").run(M.readTree("{\"id\":\"6ab4d73bc27382d0992e9286\"}"));
        assertThat(decision).contains("Cour de cassation").contains("25-15.512");
        String taxonomy = byName.get("judilibre_taxonomie").run(M.readTree("{\"id\":\"chamber\"}"));
        assertThat(taxonomy).contains("civ1 : Première chambre civile");
        assertThat(byName.get("judilibre_citant_article").run(M.readTree("{\"article\":\"4\",\"code\":\"code de procedure civile\"}")))
                .contains("6ad099957a102021375f4906");
    }

    @Test
    void shadowEcritSesAgregatsALArretEtLeStatutLesLit() throws Exception {
        db.update("UPDATE alex_mcp_judilibre.sync_state SET last_delta_ok_at = now()");
        db.update("DELETE FROM alex_mcp_judilibre.shadow_daily");
        CopyFreshness fresh = new CopyFreshness(db, java.time.Duration.ofHours(48), Clock.systemUTC());
        ShadowComparator shadow = new ShadowComparator(local, fresh, db, M, Clock.systemUTC(), 2, 100);
        Map<String, Object> query = q("query", "vie privée");
        JsonNode live = local.get("/search", query);   // the live answer stands in for JUDILIBRE: same ids
        shadow.submit("/search", query, 200, () -> live);
        shadow.submit("/decision", q("id", "6ab4d73bc27382d0992e9286"), 200, () -> local.get("/decision",
                q("id", "6ab4d73bc27382d0992e9286")));
        shadow.close();   // the API stopping: the current minute is written

        assertThat(db.queryForObject("SELECT compared FROM alex_mcp_judilibre.shadow_daily WHERE category = 'texte'", Long.class))
                .isEqualTo(1);
        assertThat(db.queryForObject("SELECT overlap_sum FROM alex_mcp_judilibre.shadow_daily WHERE category = 'texte'", Double.class))
                .isEqualTo(1.0);
        assertThat(db.queryForObject("SELECT found FROM alex_mcp_judilibre.shadow_daily WHERE category = 'decision'", Long.class))
                .isEqualTo(1);
        Map<String, Object> report = ShadowReport.of(db, "shadow");
        assertThat(report.get("valide")).as("one comparison is far from the samples").isNull();
        assertThat(report.get("jours")).isEqualTo(1);
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> cats = (Map<String, Map<String, Object>>) report.get("categories");
        assertThat(cats.get("texte").get("compared")).isEqualTo(1L);
        assertThat(cats.get("texte").get("valeur")).isEqualTo(1.0);
    }

    @Test
    void statistiquesEtSante() {
        JsonNode s = local.get("/stats", q("jurisdiction", "cc", "keys", "year"));
        // the live answer echoes its query with arrays where the schema says strings: only results are checked
        assertThat(CONTRACT.check(s.path("results"), "statsResults")).isEmpty();
        assertThat(s.path("results").path("total_decisions").asLong()).isEqualTo(8);
        assertThat(s.path("results").path("aggregated_data").toString())
                .contains("{\"key\":{\"year\":\"2026\"},\"decisions_count\":8}");
        assertThat(s.path("query").path("keys").get(0).asString()).isEqualTo("year");
        JsonNode byLoc = local.get("/stats", q("jurisdiction", "ca", "keys", "location"));
        assertThat(byLoc.path("results").path("aggregated_data").toString()).contains("{\"key\":{\"location\":\"ca_douai\"},\"decisions_count\":2}");
        assertThat(local.get("/stats", q()).path("results").path("total_decisions").asLong()).as("cc by default").isEqualTo(8);
        assertThat(local.get("/healthcheck", q()).toString()).isEqualTo("{\"status\":\"disponible\"}");
        assertThatThrownBy(() -> local.get("/export", q())).isInstanceOf(LocalJudilibreSource.NotLocal.class);
    }
}
