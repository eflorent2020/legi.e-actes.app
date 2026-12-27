package fr.alex_app.mcp.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import fr.alex_app.mcp.judilibre.JudilibreStore;
import fr.alex_app.mcp.judilibre.local.JudilibreBackend;

/**
 * Les compteurs de {@code GET /stats} (docs/STATS.md §5) sur le vrai schéma (Flyway, Postgres de production) :
 * éditions brutes vs vues {@code *_courant}, codes, {@code par_nature}, id distincts, dates par fond, et le
 * cache piloté par les marqueurs d'import (ETag stable, recalcul sur un nouvel import). Données insérées en
 * SQL pour des comptes exacts et déterministes (doublons de livraison compris).
 */
@Testcontainers
@TestMethodOrder(OrderAnnotation.class)
class StatsServiceTest {

    @Container
    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:19.0-alpine");

    static final Instant T_LEGI = Instant.parse("2026-12-26T22:49:50Z");
    static final Instant T_CAPP = Instant.parse("2026-12-21T22:49:31Z");
    static final Instant T_CASS = Instant.parse("2026-12-20T11:02:31Z");

    static JdbcTemplate jdbc;
    static StatsService service;

    @BeforeAll
    static void setUp() {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(PG.getJdbcUrl());
        ds.setCurrentSchema(fr.alex_app.mcp.Schemas.SEARCH_PATH);
        ds.setUser(PG.getUsername());
        ds.setPassword(PG.getPassword());
        fr.alex_app.mcp.Schemas.flyway(ds).load().migrate();
        jdbc = new JdbcTemplate(ds);
        JudilibreStore store = new JudilibreStore(jdbc, new TransactionTemplate(new DataSourceTransactionManager(ds)), false);
        service = new StatsService(jdbc, new JudilibreStats(jdbc, store, JudilibreBackend.LIVE, true), Clock.systemUTC());

        long legi = run("LEGI", "Freemium_legi_global_20261226-224950.tar.gz", T_LEGI);
        long capp = run("CAPP", "Freemium_capp_global_20261221-224931.tar.gz", T_CAPP);
        long cass = run("CASS", "Freemium_cass_global_20261220-110231.tar.gz", T_CASS);

        // Textes : 2 CODE (1 en vigueur), 1 LOI livrée en double (courant + non courant), 1 ARRETE, 1 sans nature.
        texte(legi, "LEGITEXT000000000001", "code_en_vigueur", "CODE", true);
        texte(legi, "LEGITEXT000000000002", "code_non_vigueur", "CODE", true);
        texte(legi, "LEGITEXT000000000003", "TNC_en_vigueur", "LOI", true);
        texte(legi, "LEGITEXT000000000003", "TNC_non_vigueur", "LOI", false);
        texte(legi, "LEGITEXT000000000004", "TNC_en_vigueur", "ARRETE", true);
        texte(legi, "LEGITEXT000000000005", "TNC_en_vigueur", null, true);
        // Articles : LEGIARTI…001 livré en double (1 courant), plus …002.
        article(legi, "LEGIARTI000000000001", "code_en_vigueur", "LEGITEXT000000000001", true);
        article(legi, "LEGIARTI000000000001", "code_non_vigueur", "LEGITEXT000000000002", false);
        article(legi, "LEGIARTI000000000002", "code_en_vigueur", "LEGITEXT000000000001", true);
        section(legi, "LEGISCTA000000000001", "code_en_vigueur", "LEGITEXT000000000001");
        section(legi, "LEGISCTA000000000002", "code_en_vigueur", "LEGITEXT000000000001");
        eli("/eli/code/2026/1/1/LEGITEXT000000000001/jo/texte", 0, "LEGITEXT000000000001");
        eli("/eli/code/2026/1/1/LEGITEXT000000000001/jo/article_1", 0, "LEGIARTI000000000001");
        eli("/eli/loi/2026/1/1/LEGITEXT000000000003/jo/texte", 0, "LEGITEXT000000000003");
        // Arrêts : CASS 3 éditions dont 2 du même id (global + chambre), CAPP 2.
        decision(cass, "JURITEXT000000000001", "cass", "global");
        decision(cass, "JURITEXT000000000001", "cass", "civile");
        decision(cass, "JURITEXT000000000002", "cass", "global");
        decision(capp, "JURITEXT000000000003", "capp", "global");
        decision(capp, "JURITEXT000000000004", "capp", "global");
    }

    @Test
    @Order(1)
    @SuppressWarnings("unchecked")
    void countersFollowTheRules() {
        Map<String, Object> body = service.current().body();
        Map<String, Object> legi = (Map<String, Object>) body.get("legifrance");
        assertThat(legi.get("articles")).isEqualTo(3L);
        assertThat(legi.get("articles_courants")).isEqualTo(2L);
        assertThat(legi.get("textes")).isEqualTo(6L);
        assertThat(legi.get("textes_courants")).isEqualTo(5L);
        assertThat(legi.get("codes")).isEqualTo(2L);
        assertThat(legi.get("codes_en_vigueur")).isEqualTo(1L);
        assertThat(legi.get("sections")).isEqualTo(2L);
        assertThat(legi.get("listes_versions")).isEqualTo(3L);
        assertThat(legi.get("dernier_import")).isEqualTo(T_LEGI);
        Map<String, Object> parNature = (Map<String, Object>) legi.get("par_nature");
        assertThat(parNature.get("CODE")).isEqualTo(2L);
        assertThat(parNature.get("LOI")).isEqualTo(1L);
        assertThat(parNature.get("ARRETE")).isEqualTo(1L);
        assertThat(parNature.get("SANS_NATURE")).isEqualTo(1L);
        assertThat(parNature.values().stream().mapToLong(v -> (Long) v).sum()).isEqualTo(5L);

        Map<String, Object> juri = (Map<String, Object>) body.get("jurisprudence");
        assertThat(juri.get("decisions")).isEqualTo(5L);
        assertThat(juri.get("decisions_distinctes")).isEqualTo(4L);
        Map<String, Object> cass = (Map<String, Object>) juri.get("cass");
        Map<String, Object> capp = (Map<String, Object>) juri.get("capp");
        assertThat(cass.get("decisions")).isEqualTo(3L);
        assertThat(cass.get("dernier_import")).isEqualTo(T_CASS);
        assertThat(capp.get("decisions")).isEqualTo(2L);
        assertThat(capp.get("dernier_import")).isEqualTo(T_CAPP);

        // Mode live sans contrôle : judilibre indisponible, le reste est servi.
        Map<String, Object> judilibre = (Map<String, Object>) body.get("judilibre");
        assertThat(judilibre.get("decisions")).isNull();
        assertThat(judilibre.get("source")).isEqualTo("indisponible");
        assertThat(body.get("genere_le")).isNotNull();
    }

    @Test
    @Order(2)
    void etagIsStableUntilANewImport() {
        String before = service.current().etag();
        assertThat(service.current().etag()).isEqualTo(before);
        assertThat(service.current().body()).isSameAs(service.current().body());

        long delta = run("LEGI", "LEGI_20261227-220000.tar.gz", Instant.parse("2026-12-27T22:00:00Z"));
        article(delta, "LEGIARTI000000000003", "code_en_vigueur", "LEGITEXT000000000001", true);

        StatsService.Result after = service.current();
        assertThat(after.etag()).isNotEqualTo(before);
        assertThat(((Map<?, ?>) after.body().get("legifrance")).get("articles")).isEqualTo(4L);
        assertThat(((Map<?, ?>) after.body().get("legifrance")).get("dernier_import"))
                .isEqualTo(Instant.parse("2026-12-27T22:00:00Z"));
        assertThat(after.lastModified()).isEqualTo(Instant.parse("2026-12-27T22:00:00Z"));
    }

    // ------------------------------------------------------------------ fixtures SQL

    static long run(String dataset, String archive, Instant finished) {
        return jdbc.queryForObject("INSERT INTO import_run (archive, kind, archive_ts, status, dataset, finished_at) "
                + "VALUES (?, 'FULL', ?, 'DONE', ?, ?) RETURNING id", Long.class, archive, Timestamp.from(finished),
                dataset, Timestamp.from(finished));
    }

    static void texte(long runId, String id, String fond, String nature, boolean courant) {
        jdbc.update("INSERT INTO texte_version (id, fond, texte_dir, cid, nature, courant, import_run_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)", id, fond, id, id, nature, courant, runId);
    }

    static void article(long runId, String id, String fond, String dir, boolean courant) {
        jdbc.update("INSERT INTO article (id, fond, texte_dir, courant, import_run_id) VALUES (?, ?, ?, ?, ?)",
                id, fond, dir, courant, runId);
    }

    static void section(long runId, String id, String fond, String dir) {
        jdbc.update("INSERT INTO section_ta (id, fond, texte_dir, import_run_id) VALUES (?, ?, ?, ?)",
                id, fond, dir, runId);
    }

    static void eli(String eli, int position, String id) {
        jdbc.update("INSERT INTO eli_version (eli, position, id) VALUES (?, ?, ?)", eli, position, id);
    }

    static void decision(long runId, String id, String fond, String dir) {
        jdbc.update("INSERT INTO decision (id, fond, texte_dir, import_run_id) VALUES (?, ?, ?, ?)",
                id, fond, dir, runId);
    }
}
