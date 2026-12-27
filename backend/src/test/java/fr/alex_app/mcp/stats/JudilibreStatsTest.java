package fr.alex_app.mcp.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
 * Le bloc judilibre de {@code GET /stats} (docs/STATS.md §6) : live/shadow → dernier contrôle distant par
 * juridiction ; local → copie (règle {@code to_be_deleted}) ; rien → indisponible. Aucun appel PISTE.
 */
@Testcontainers
class JudilibreStatsTest {

    @Container
    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:19.0-alpine");

    static final Instant CHECKED = Instant.parse("2026-12-26T23:10:43Z");

    static JdbcTemplate jdbc;
    static JudilibreStore store;

    @BeforeAll
    static void setUp() {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(PG.getJdbcUrl());
        ds.setCurrentSchema(fr.alex_app.mcp.Schemas.SEARCH_PATH);
        ds.setUser(PG.getUsername());
        ds.setPassword(PG.getPassword());
        fr.alex_app.mcp.Schemas.flyway(ds).load().migrate();
        jdbc = new JdbcTemplate(ds);
        store = new JudilibreStore(jdbc, new TransactionTemplate(new DataSourceTransactionManager(ds)), false);
    }

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM alex_mcp_judilibre.stats_snapshot");
        jdbc.update("DELETE FROM alex_mcp_judilibre.decision");
        jdbc.update("UPDATE alex_mcp_judilibre.sync_state SET last_delta_ok_at = NULL");
    }

    @Test
    @SuppressWarnings("unchecked")
    void liveAndShadowReadTheLatestRemoteControl() {
        // Un contrôle ancien (ignoré) puis le dernier, par juridiction.
        snapshot(Instant.parse("2026-12-20T00:00:00Z"), "cc", 2024, 10, 10);
        snapshot(CHECKED, "cc", 2024, 100, 100);
        snapshot(CHECKED, "cc", 2025, 200, 200);
        snapshot(CHECKED, "ca", 2025, 50, 50);
        for (JudilibreBackend mode : new JudilibreBackend[] { JudilibreBackend.LIVE, JudilibreBackend.SHADOW }) {
            Map<String, Object> b = new JudilibreStats(jdbc, store, mode, true).block();
            assertThat(b.get("decisions")).isEqualTo(350L);
            assertThat(b.get("source")).isEqualTo("controle_distant");
            assertThat(b.get("date_reference")).isEqualTo(CHECKED);
            Map<String, Object> par = (Map<String, Object>) b.get("par_juridiction");
            assertThat(par.get("cc")).isEqualTo(300L);
            assertThat(par.get("ca")).isEqualTo(50L);
        }
    }

    @Test
    void liveWithoutControlIsUnavailable() {
        Map<String, Object> b = new JudilibreStats(jdbc, store, JudilibreBackend.LIVE, true).block();
        assertThat(b.get("decisions")).isNull();
        assertThat(b.get("source")).isEqualTo("indisponible");
        assertThat(b.get("date_reference")).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void localReadsTheCopyWithTheToBeDeletedRule() {
        Instant sync = Instant.parse("2026-12-26T23:10:20Z");
        jdbc.update("UPDATE alex_mcp_judilibre.sync_state SET last_delta_ok_at = ?", Timestamp.from(sync));
        decision("d1", "cc", false);
        decision("d2", "cc", true);   // to_be_deleted
        decision("d3", "ca", false);

        Map<String, Object> withDeleted = new JudilibreStats(jdbc, store, JudilibreBackend.LOCAL, true).block();
        assertThat(withDeleted.get("decisions")).isEqualTo(3L);
        assertThat(withDeleted.get("source")).isEqualTo("copie_locale");
        assertThat(withDeleted.get("date_reference")).isEqualTo(sync);
        assertThat(((Map<String, Object>) withDeleted.get("par_juridiction")).get("cc")).isEqualTo(2L);

        Map<String, Object> withoutDeleted = new JudilibreStats(jdbc, store, JudilibreBackend.LOCAL, false).block();
        assertThat(withoutDeleted.get("decisions")).isEqualTo(2L);
        assertThat(((Map<String, Object>) withoutDeleted.get("par_juridiction")).get("cc")).isEqualTo(1L);
    }

    @Test
    void localEmptyCopyIsUnavailable() {
        Map<String, Object> b = new JudilibreStats(jdbc, store, JudilibreBackend.LOCAL, true).block();
        assertThat(b.get("decisions")).isNull();
        assertThat(b.get("source")).isEqualTo("indisponible");
    }

    static void snapshot(Instant at, String jurisdiction, int year, int remote, int local) {
        jdbc.update("INSERT INTO alex_mcp_judilibre.stats_snapshot (checked_at, jurisdiction, year, remote_count, "
                + "local_count, tolerance) VALUES (?, ?, ?, ?, ?, 0)", Timestamp.from(at), jurisdiction, year, remote, local);
    }

    static void decision(String id, String jurisdiction, boolean toBeDeleted) {
        jdbc.update("INSERT INTO alex_mcp_judilibre.decision (id, jurisdiction, to_be_deleted, doc) "
                + "VALUES (?, ?, ?, '{}')", id, jurisdiction, toBeDeleted);
    }
}
