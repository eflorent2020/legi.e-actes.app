package fr.alex_app.mcp.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Resumable rebuilds (docs/JUDILIBRE-importer.md §10, plan phase B1) on the production Postgres and
 * Elasticsearch images: a rebuild stopped half-way carries on in the same index and ends with the same
 * documents as a rebuild in one go; a document changed during the rebuild is there after the swap; orphan
 * indices are deleted; a sync resumes an interrupted rebuild instead of draining into the old index.
 */
@Testcontainers
class SearchIndexerIntegrationTest {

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

    static final int DECISIONS = 23;
    static JdbcTemplate jdbc;
    static ElasticsearchClient es;
    static int run;

    SearchIndexer indexer;
    String prefix;

    @BeforeAll
    static void setUp() {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(PG.getJdbcUrl());
        ds.setCurrentSchema(fr.alex_app.mcp.Schemas.SEARCH_PATH);
        ds.setUser(PG.getUsername());
        ds.setPassword(PG.getPassword());
        fr.alex_app.mcp.Schemas.flyway(ds).load().migrate();
        jdbc = new JdbcTemplate(ds);
        es = ElasticsearchClient.of(b -> b.host("http://" + ES.getHost() + ":" + ES.getMappedPort(9200)));
        long importRun = jdbc.queryForObject("""
                INSERT INTO import_run (archive, kind, archive_ts, status) VALUES ('CASS_test.tar.gz', 'FULL', now(), 'DONE')
                RETURNING id""", Long.class);
        for (int i = 0; i < DECISIONS; i++) {
            // the same id twice under two branches, like DILA ships a few decisions: the keyset is composite
            String id = "JURITEXT%09d".formatted(i / 2);
            String dir = i % 2 == 0 ? "global" : "civile";
            jdbc.update("INSERT INTO decision (id, fond, texte_dir, titre, bloc_textuel, import_run_id) VALUES (?, 'cass', ?, ?, ?, ?)",
                    id, dir, "Décision " + i, "<p>Motifs " + i + "</p>", importRun);
        }
    }

    @BeforeEach
    void freshIndexer() {
        prefix = "t" + (++run);   // every test its own aliases and indices
        indexer = new SearchIndexer(es, jdbc, JsonMapper.builder().build(), prefix, false);
        indexer.chunk = 5;
        jdbc.update("DELETE FROM search_rebuild");
        jdbc.update("DELETE FROM search_outbox");
    }

    @Test
    void unRebuildInterrompuReprendDansLeMemeIndexEtDonneLesMemesDocuments() throws Exception {
        indexer.afterChunk = n -> {
            if (n == 10) {
                throw new IllegalStateException("arrêt simulé");
            }
        };
        assertThatThrownBy(indexer::rebuild).hasMessageContaining("arrêt simulé");   // articles, textes: empty
        SearchIndexer.Progress p = indexer.running(SearchIndexer.Kind.DECISION);
        assertThat(p).isNotNull();
        assertThat(p.docs()).isEqualTo(10);
        assertThat(aliasTargets(SearchIndexer.Kind.DECISION)).isEmpty();

        indexer.afterChunk = n -> {
        };
        indexer.rebuild();

        assertThat(indexer.running(SearchIndexer.Kind.DECISION)).isNull();
        assertThat(aliasTargets(SearchIndexer.Kind.DECISION)).containsExactly(p.index());   // the same index
        assertThat(ids(SearchIndexer.Kind.DECISION)).isEqualTo(expectedIds());
        assertThat(jdbc.queryForObject("SELECT docs FROM search_rebuild WHERE kind = 'decision'", Long.class))
                .isEqualTo(DECISIONS);
    }

    @Test
    void unDocumentModifieOuSupprimePendantLeRebuildEstAJourApresLaBascule() throws Exception {
        indexer.afterChunk = n -> {
            if (n == 5) {   // JURITEXT000000000 (both copies) already indexed: change one, delete the other
                jdbc.update("UPDATE decision SET titre = 'Titre corrigé' WHERE id = 'JURITEXT000000000' AND texte_dir = 'global'");
                jdbc.update("INSERT INTO search_outbox (doc_id, kind) VALUES ('cass:global:JURITEXT000000000', 'decision')");
                jdbc.update("INSERT INTO search_outbox (doc_id, kind) VALUES ('cass:civile:JURITEXT000000000', 'decision')");
                jdbc.update("DELETE FROM decision WHERE id = 'JURITEXT000000000' AND texte_dir = 'civile'");
            }
        };
        try {
            indexer.rebuild();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM search_outbox", Integer.class))
                    .as("queued after the rebuild started: not purged, drained right after the swap").isZero();
            es.indices().refresh(r -> r.index(indexer.alias(SearchIndexer.Kind.DECISION)));
            Set<String> expected = expectedIds();
            expected.remove("cass:civile:JURITEXT000000000");
            assertThat(ids(SearchIndexer.Kind.DECISION)).isEqualTo(expected);
            var doc = es.get(g -> g.index(indexer.alias(SearchIndexer.Kind.DECISION)).id("cass:global:JURITEXT000000000"),
                    java.util.Map.class);
            assertThat(doc.source()).containsEntry("titre", "Titre corrigé");
        } finally {
            jdbc.update("""
                    INSERT INTO decision (id, fond, texte_dir, titre, bloc_textuel, import_run_id)
                    SELECT 'JURITEXT000000000', 'cass', 'civile', 'Décision 1', '<p>Motifs 1</p>', min(id) FROM import_run
                    ON CONFLICT DO NOTHING""");
            jdbc.update("UPDATE decision SET titre = 'Décision 0' WHERE id = 'JURITEXT000000000' AND texte_dir = 'global'");
        }
    }

    @Test
    void lesIndexOrphelinsSontSupprimesAuDemarrage() throws Exception {
        indexer.rebuild();
        String live = aliasTargets(SearchIndexer.Kind.DECISION).iterator().next();
        String orphan = indexer.alias(SearchIndexer.Kind.DECISION) + "_19990101000000";
        es.indices().create(c -> c.index(orphan));

        indexer.sync();

        assertThat(es.indices().exists(e -> e.index(orphan)).value()).isFalse();
        assertThat(es.indices().exists(e -> e.index(live)).value()).isTrue();
        assertThat(ids(SearchIndexer.Kind.DECISION)).isEqualTo(expectedIds());
    }

    @Test
    void unSyncTermineLeRebuildInterrompuAvantDeViderLOutbox() throws Exception {
        indexer.rebuild();
        String old = aliasTargets(SearchIndexer.Kind.DECISION).iterator().next();
        indexer.afterChunk = n -> {
            if (n == 15) {
                throw new IllegalStateException("arrêt simulé");
            }
        };
        assertThatThrownBy(indexer::rebuild).hasMessageContaining("arrêt simulé");
        String building = indexer.running(SearchIndexer.Kind.DECISION).index();
        assertThat(building).isNotEqualTo(old);
        // a change to a document the interrupted rebuild has already passed
        jdbc.update("UPDATE decision SET titre = 'Après coupure' WHERE id = 'JURITEXT000000001' AND texte_dir = 'global'");
        jdbc.update("INSERT INTO search_outbox (doc_id, kind) VALUES ('cass:global:JURITEXT000000001', 'decision')");

        indexer.afterChunk = n -> {
        };
        indexer.sync();   // the nightly sync after the crash

        assertThat(aliasTargets(SearchIndexer.Kind.DECISION)).containsExactly(building);
        assertThat(es.indices().exists(e -> e.index(old)).value()).isFalse();
        es.indices().refresh(r -> r.index(indexer.alias(SearchIndexer.Kind.DECISION)));
        var doc = es.get(g -> g.index(indexer.alias(SearchIndexer.Kind.DECISION)).id("cass:global:JURITEXT000000001"),
                java.util.Map.class);
        assertThat(doc.source()).containsEntry("titre", "Après coupure");
        jdbc.update("UPDATE decision SET titre = 'Décision 2' WHERE id = 'JURITEXT000000001' AND texte_dir = 'global'");
    }

    @Test
    void unRebuildDontLIndexADisparuRepartDeZero() throws Exception {
        indexer.afterChunk = n -> {
            if (n == 5) {
                throw new IllegalStateException("arrêt simulé");
            }
        };
        assertThatThrownBy(indexer::rebuild).hasMessageContaining("arrêt simulé");
        String lost = indexer.running(SearchIndexer.Kind.DECISION).index();
        es.indices().delete(d -> d.index(lost));

        indexer.afterChunk = n -> {
        };
        indexer.rebuild();

        assertThat(ids(SearchIndexer.Kind.DECISION)).isEqualTo(expectedIds());
        assertThat(jdbc.queryForObject("SELECT docs FROM search_rebuild WHERE kind = 'decision'", Long.class))
                .isEqualTo(DECISIONS);
    }

    @Test
    void indexJudilibreConstruitSeulementSurReglageEtCherchableParZone() throws Exception {
        tools.jackson.databind.node.ObjectNode api = (tools.jackson.databind.node.ObjectNode) JsonMapper.builder().build()
                .readTree(java.nio.file.Files.readString(java.nio.file.Path.of("src/test/resources/judilibre/judilibre-decision.json")));
        String text = api.remove("text").asString();
        for (int i = 0; i < 7; i++) {
            jdbc.update("""
                    INSERT INTO alex_mcp_judilibre.decision (id, jurisdiction, chamber, number, numbers, publication, decision_date,
                        update_date, update_datetime, text, doc)
                    VALUES (?, 'cc', 'civ2', '18-19.080', '{18-19.080}', ?::text[], '2020-01-23', '2024-02-28', now(), ?, ?::jsonb)
                    ON CONFLICT (id) DO NOTHING""", "5fca5db8be79ae407b0af0a" + i, i == 0 ? "{b}" : "{}", text, api.toString());
        }
        String alias = prefix + "_judilibre";
        indexer.rebuild();
        assertThat(es.indices().existsAlias(a -> a.name(alias)).value()).as("ALEX_MCP_JUDILIBRE_INDEX=false").isFalse();

        SearchIndexer on = new SearchIndexer(es, jdbc, JsonMapper.builder().build(), prefix, true);
        on.chunk = 3;
        on.sync();   // alias missing: built

        assertThat(es.count(c -> c.index(alias)).count()).isEqualTo(7);
        var motifs = es.search(q -> q.index(alias).query(m -> m.match(t -> t.field("moyens").query("griefs"))),
                Void.class);
        assertThat(motifs.hits().total().value()).isEqualTo(7);
        var bulletin = es.search(q -> q.index(alias).query(m -> m.term(t -> t.field("pub_rank").value(4))), Void.class);
        assertThat(bulletin.hits().total().value()).isEqualTo(1);
        var numero = es.search(q -> q.index(alias).query(m -> m.term(t -> t.field("numbers").value("18-19.080"))), Void.class);
        assertThat(numero.hits().total().value()).isEqualTo(7);

        // documents built by an older version (mappings._meta.document_version): the next sync rebuilds them
        String before = aliasTargets(SearchIndexer.Kind.JUDILIBRE).iterator().next();
        es.indices().putMapping(m -> m.index(alias).meta("document_version", co.elastic.clients.json.JsonData.of(1)));
        assertThat(on.mappingOutdated(SearchIndexer.Kind.JUDILIBRE)).isTrue();
        on.sync();
        assertThat(aliasTargets(SearchIndexer.Kind.JUDILIBRE)).doesNotContain(before).hasSize(1);
        assertThat(on.mappingOutdated(SearchIndexer.Kind.JUDILIBRE)).isFalse();

        // a deletion queued by the store reaches the index at the next sync
        jdbc.update("DELETE FROM alex_mcp_judilibre.decision WHERE id = '5fca5db8be79ae407b0af0a6'");
        jdbc.update("INSERT INTO search_outbox (doc_id, kind) VALUES ('5fca5db8be79ae407b0af0a6', 'judilibre')");
        on.sync();
        es.indices().refresh(r -> r.index(alias));
        assertThat(es.count(c -> c.index(alias)).count()).isEqualTo(6);
    }

    @Test
    void laRequeteDeMorceauSuitLeJeuDeCles() {
        assertThat(SearchIndexer.Kind.DECISION.chunkSelect(true))
                .contains("WHERE (id, fond, texte_dir) > (?, ?, ?) ORDER BY id, fond, texte_dir LIMIT ?");
        assertThat(SearchIndexer.Kind.ARTICLE.chunkSelect(false)).endsWith("FROM article_courant ORDER BY id LIMIT ?");
    }

    // ------------------------------------------------------------------ helpers

    private Set<String> aliasTargets(SearchIndexer.Kind kind) throws IOException {
        String alias = indexer.alias(kind);
        return es.indices().existsAlias(a -> a.name(alias)).value()
                ? es.indices().getAlias(a -> a.name(alias)).aliases().keySet()
                : Set.of();
    }

    private Set<String> ids(SearchIndexer.Kind kind) throws IOException {
        var res = es.search(s -> s.index(indexer.alias(kind)).size(1000).source(src -> src.fetch(false)), Void.class);
        Set<String> out = new TreeSet<>();
        res.hits().hits().forEach(h -> out.add(h.id()));
        return out;
    }

    private static Set<String> expectedIds() {
        List<String> keys = jdbc.queryForList("SELECT fond || ':' || texte_dir || ':' || id FROM decision", String.class);
        return new TreeSet<>(keys);
    }
}
