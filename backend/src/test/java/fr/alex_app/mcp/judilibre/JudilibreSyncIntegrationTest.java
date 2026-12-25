package fr.alex_app.mcp.judilibre;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.ObjectMapper;

/**
 * La copie JUDILIBRE de bout en bout, sur un vrai Postgres (migrations Flyway) et un faux JUDILIBRE : règles
 * d'écriture, import complet avec panne puis reprise, tranches de bord et sans date, pause quota par commande,
 * delta (création, mise à jour, suppression, 404), repli par /scan, contrôle /stats, rejeu sans résurrection,
 * purge des archives, statut. Les étapes s'enchaînent sur la même base (ordre fixé).
 */
@Testcontainers
@TestMethodOrder(OrderAnnotation.class)
class JudilibreSyncIntegrationTest {

    @Container
    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:19.0-alpine");

    static final ObjectMapper M = new ObjectMapper();
    static final int THIS_YEAR = LocalDate.now(ZoneOffset.UTC).getYear();

    @TempDir
    static Path archives;
    static JdbcTemplate jdbc;
    static JudilibreStore store;
    static FakeJudilibre fake;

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
        fake = new FakeJudilibre();
        Instant v = Instant.parse("2026-01-10T08:00:00Z");
        fake.put("cc24a", "cc", "2024-03-01", v.toString());
        fake.put("cc24b", "cc", "2024-05-01", v.toString());
        fake.put("cc24c", "cc", "2024-07-01", v.toString());
        fake.put("cc25a", "cc", "2025-02-01", v.toString());
        fake.put("cc25b", "cc", "2025-09-01", v.toString());
        fake.put("cc1890", "cc", "1890-06-01", v.toString());      // tranche de bord « avant 1950 »
        fake.put("ccNoDate", "cc", "", v.toString());              // invisible aux filtres de date
        fake.put("ca25a", "ca", "2025-01-15", v.toString());
        fake.put("ca25b", "ca", "2025-03-15", v.toString());
        fake.put("ca25c", "ca", "2025-11-15", v.toString());
    }

    @AfterAll
    static void tearDown() {
        fake.piste.close();
    }

    static JudilibreSettings settings(long dailyCalls) {
        return new JudilibreSettings(1000, 2, dailyCalls, 50_000_000_000L, 10_000, 200_000, archives, false, true);
    }

    static JudilibreSync sync(long dailyCalls) {
        // horloge réelle (comme en production : celle des pierres tombales) ; les attentes ne dorment pas
        return JudilibreFactory.create(store, settings(dailyCalls), M, fake.url(), fake.oauthUrl(), "id", "secret",
                java.time.Clock.systemUTC(), d -> { }, () -> false);
    }

    static long count(String where) {
        return jdbc.queryForObject("SELECT count(*) FROM alex_mcp_judilibre.decision WHERE " + where, Long.class);
    }

    static DecisionRow row(String id, String juri, String version) {
        return DecisionRow.of(fake.put(id, juri, "2020-01-01", version).deepCopy());
    }

    @Test
    @Order(1)
    void lesMigrationsRangentChaqueTableDansSonSchema() {
        java.util.function.Function<String, List<String>> tables = schema -> jdbc.queryForList(
                "SELECT tablename FROM pg_tables WHERE schemaname = ? ORDER BY 1", String.class, schema);
        assertThat(tables.apply("alex_mcp_legi")).containsExactlyInAnyOrder("article", "texte_version", "texte_struct",
                "section_ta", "structure_item", "lien", "eli_version", "eli_alias", "decision", "decision_lien");
        assertThat(tables.apply("alex_mcp")).containsExactlyInAnyOrder("flyway_schema_history", "import_run",
                "search_outbox", "search_rebuild");
        assertThat(tables.apply("alex_mcp_judilibre")).containsExactlyInAnyOrder("run", "decision", "tombstone",
                "taxonomy", "slice", "history", "sync_state", "stats_snapshot", "quota_usage", "shadow_daily",
                "shadow_miss");   // V6
        assertThat(tables.apply("public")).isEmpty();
        assertThat(jdbc.queryForList("SELECT viewname FROM pg_views WHERE schemaname = 'alex_mcp_legi'", String.class))
                .containsExactlyInAnyOrder("texte_courant", "article_courant", "section_courante");
        assertThat(jdbc.queryForObject("SHOW search_path", String.class)).isEqualTo(fr.alex_app.mcp.Schemas.SEARCH_PATH);
    }

    @Test
    @Order(2)
    void reglesDEcriturePasDeRegressionNiDeResurrection() {
        Instant t1 = Instant.parse("2026-02-01T00:00:00Z");
        Instant t2 = Instant.parse("2026-03-01T00:00:00Z");
        store.applyBatch(List.of(row("wr1", "zz", t2.toString())), t2, null, null, null, null);
        // un lot plus ancien n'écrase pas une version plus récente
        int written = store.applyBatch(List.of(row("wr1", "zz", t1.toString())), t1, null, null, null, null);
        assertThat(written).isZero();
        assertThat(jdbc.queryForObject("SELECT update_datetime FROM alex_mcp_judilibre.decision WHERE id = 'wr1'",
                java.sql.Timestamp.class).toInstant()).isEqualTo(t2);
        // supprimée à t3 : un lot récupéré avant t3 ne la réinsère pas
        Instant t3 = Instant.parse("2026-04-01T00:00:00Z");
        assertThat(store.delete("wr1", t3)).isTrue();
        store.applyBatch(List.of(row("wr1", "zz", t2.toString())), t3.minusSeconds(60), null, null, null, null);
        assertThat(count("id = 'wr1'")).isZero();
        // republiée après : réinsérée, pierre tombale retirée
        Instant t4 = Instant.parse("2026-05-01T00:00:00Z");
        store.applyBatch(List.of(row("wr1", "zz", t4.toString())), t4, null, null, null, null);
        assertThat(count("id = 'wr1'")).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alex_mcp_judilibre.tombstone WHERE id = 'wr1'", Long.class))
                .isZero();
    }

    @Test
    @Order(3)
    void leMenageGardeCeQueLeDeltaACreePendantLePassage() {
        Instant old = Instant.now().minus(Duration.ofHours(2));
        store.applyBatch(List.of(row("swOld", "zz", old.toString())), old, null, null, null, null);
        long runId = store.createRun("CHECK");
        JudilibreStore.Run run = store.run(runId).orElseThrow();
        Instant late = run.startedAt().plusSeconds(60);
        store.applyBatch(List.of(row("swLate", "zz", late.toString())), late, null, null, null, null);
        List<String> swept = store.sweep(runId, run.startedAt(), "zz", null, null);
        assertThat(swept).contains("swOld").doesNotContain("swLate");
        assertThat(count("id = 'swLate'")).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alex_mcp_judilibre.tombstone WHERE id = 'swOld'", Long.class))
                .isOne();
        store.setRunStatus(runId, "DONE", null);
    }

    @Test
    @Order(4)
    void importCompletPanneRepriseEtCompletude() throws Exception {
        fake.failScanAfter = 3;
        assertThat(sync(50_000).full(List.of(), false)).isEqualTo(JudilibreSync.Outcome.INCOMPLETE);
        long runId = store.unfinished("FULL").orElseThrow().id();
        assertThat(store.sliceCounts(runId)).containsKey("FAILED");
        long before = count("jurisdiction IN ('cc', 'ca')");
        assertThat(before).isBetween(1L, 9L);

        fake.failScanAfter = -1;
        // le timer de reprise (--resume-only) reprend le passage inachevé
        assertThat(sync(50_000).full(List.of(), true)).isEqualTo(JudilibreSync.Outcome.DONE);
        assertThat(store.lastDone("FULL").orElseThrow().id()).isEqualTo(runId);
        assertThat(count("jurisdiction = 'cc'")).isEqualTo(7);
        assertThat(count("jurisdiction = 'ca'")).isEqualTo(3);
        assertThat(count("id = 'cc1890'")).isOne();
        assertThat(count("id = 'ccNoDate'")).as("tranche « nodate »").isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alex_mcp_judilibre.slice WHERE run_id = ? AND mode = 'nodate'",
                Long.class, runId)).isEqualTo(1);
        assertThat(store.state().historyDate()).isNotNull();
        assertThat(store.state().lastFullRunId()).isEqualTo(runId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alex_mcp_judilibre.stats_snapshot", Long.class)).isPositive();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alex_mcp_judilibre.taxonomy", Long.class)).isPositive();
        assertThat(jdbc.queryForObject("SELECT sum(calls) FROM alex_mcp_judilibre.quota_usage WHERE scope = 'full'",
                Long.class)).isPositive();
        try (Stream<Path> files = Files.walk(archives)) {
            assertThat(files.filter(p -> p.toString().endsWith(".ndjson.gz")).count()).isPositive();
        }
        // sans resume-only ni passage à reprendre, le timer ne démarre rien
        assertThat(sync(50_000).full(List.of(), true)).isEqualTo(JudilibreSync.Outcome.SKIPPED);
    }

    @Test
    @Order(5)
    void pauseDeLImportSansBloquerLeDelta() throws Exception {
        JudilibreSync tight = sync(2);
        assertThat(tight.full(List.of(), false)).isEqualTo(JudilibreSync.Outcome.PAUSED);
        assertThat(store.state().fullPausedUntil()).isAfter(Instant.now());
        assertThat(store.state().fullPausedReason()).isEqualTo("daily_calls");
        assertThat(store.state().deltaPausedUntil()).isNull();
        // le delta passe pendant la pause de l'import
        fake.publish("ccNew", "cc", THIS_YEAR + "-01-02", Instant.now());
        assertThat(tight.delta()).isEqualTo(JudilibreSync.Outcome.DONE);
        assertThat(count("id = 'ccNew'")).isOne();
        // relance de l'import avant l'heure : aucun appel HTTP
        int calls = fake.requests();
        assertThat(sync(50_000).full(List.of(), false)).isEqualTo(JudilibreSync.Outcome.PAUSED);
        assertThat(fake.requests()).isEqualTo(calls);
        // fin de pause : l'import reprend et se termine
        store.clearPause(Scope.FULL);
        assertThat(sync(50_000).full(List.of(), true)).isEqualTo(JudilibreSync.Outcome.DONE);
        assertThat(count("id = 'ccNew'")).as("créée par le delta pendant le passage : gardée").isOne();
    }

    @Test
    @Order(6)
    void deltaCreationMiseAJourSuppressionEt404() throws Exception {
        Instant now = Instant.now();
        fake.publish("cc26x", "cc", THIS_YEAR + "-02-02", now);
        fake.update("cc24a", now.plusMillis(1));
        fake.remove("cc25a", now.plusMillis(2));
        fake.publish("ghost", "cc", THIS_YEAR + "-02-03", now.plusMillis(3));
        fake.gone.add("ghost");
        assertThat(sync(50_000).delta()).isEqualTo(JudilibreSync.Outcome.DONE);
        assertThat(count("id = 'cc26x'")).isOne();
        assertThat(jdbc.queryForObject("SELECT text FROM alex_mcp_judilibre.decision WHERE id = 'cc24a'", String.class))
                .contains(now.plusMillis(1).toString());
        assertThat(count("id IN ('cc25a', 'ghost')")).isZero();
        assertThat(jdbc.queryForList("SELECT id FROM alex_mcp_judilibre.tombstone", String.class)).contains("cc25a", "ghost");
        assertThat(store.state().historyDate()).isAfterOrEqualTo(now.plusMillis(3)
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        assertThat(store.state().lastDeltaOkAt()).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alex_mcp_judilibre.history WHERE NOT applied", Long.class))
                .isZero();
    }

    @Test
    @Order(7)
    void repliParScanQuandLeDernierDeltaEstTropAncien() throws Exception {
        jdbc.update("UPDATE alex_mcp_judilibre.sync_state SET last_delta_ok_at = ?",
                JudilibreStore.utc(Instant.now().minus(Duration.ofDays(8))));
        fake.put("fb1", "ca", THIS_YEAR + "-03-03", Instant.now().toString()); // mise à jour hors historique
        int updateScans = (int) fake.piste.requests().stream()
                .filter(r -> r.path().endsWith("/scan") && r.query().contains("date_type=update")).count();
        assertThat(sync(50_000).delta()).isEqualTo(JudilibreSync.Outcome.DONE);
        assertThat(fake.piste.requests().stream()
                .filter(r -> r.path().endsWith("/scan") && r.query().contains("date_type=update")).count())
                .isGreaterThan(updateScans);
        assertThat(count("id = 'fb1'")).isOne();
    }

    @Test
    @Order(8)
    void controleEcartRefaitLaTranche() throws Exception {
        jdbc.update("DELETE FROM alex_mcp_judilibre.decision WHERE id = 'cc24b'"); // une décision perdue localement
        assertThat(sync(50_000).check(Scope.DELTA)).isEqualTo(JudilibreSync.Outcome.DONE);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alex_mcp_judilibre.stats_snapshot WHERE jurisdiction = 'cc' "
                + "AND year = 2024 AND remote_count <> local_count", Long.class)).isOne();
        assertThat(count("id = 'cc24b'")).as("tranche cc 2024 refaite").isOne();
        // contrôle suivant : plus d'écart sur les années passées
        sync(50_000).check(Scope.DELTA);
        Instant last = jdbc.queryForObject("SELECT max(checked_at) FROM alex_mcp_judilibre.stats_snapshot",
                java.sql.Timestamp.class).toInstant();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alex_mcp_judilibre.stats_snapshot WHERE checked_at = ? AND "
                + "year > 0 AND year < ? AND remote_count <> local_count", Long.class, JudilibreStore.utc(last),
                THIS_YEAR)).isZero();
    }

    @Test
    @Order(9)
    void rejeuSansResurrectionEtPurgeDesArchives() throws Exception {
        List<String> ids = jdbc.queryForList("SELECT id FROM alex_mcp_judilibre.decision WHERE jurisdiction IN ('cc', 'ca') "
                + "ORDER BY id", String.class);
        jdbc.update("DELETE FROM alex_mcp_judilibre.decision WHERE jurisdiction IN ('cc', 'ca')");
        assertThat(sync(50_000).replay()).isEqualTo(JudilibreSync.Outcome.DONE);
        assertThat(jdbc.queryForList("SELECT id FROM alex_mcp_judilibre.decision WHERE jurisdiction IN ('cc', 'ca') "
                + "ORDER BY id", String.class)).isEqualTo(ids);
        assertThat(ids).doesNotContain("cc25a", "ghost");

        NdjsonArchive archive = new NdjsonArchive(archives, M);
        assertThat(archivedIds(archive)).contains("cc25a");
        assertThat(archive.purge()).isPositive();
        assertThat(archivedIds(archive)).doesNotContain("cc25a", "ghost");
    }

    private static Set<String> archivedIds(NdjsonArchive archive) throws Exception {
        Set<String> out = new java.util.HashSet<>();
        long full = store.lastDone("FULL").orElseThrow().id();
        for (NdjsonArchive.Lot lot : archive.replayPlan(full)) {
            archive.read(lot, d -> out.add(d.path("id").asString("")));
        }
        return out;
    }

    @Test
    @Order(10)
    void statutEtAlertes() {
        JudilibreStatus status = new JudilibreStatus(jdbc, store, M, java.time.Clock.systemUTC(), "live", () -> null);
        var s = status.status();
        assertThat(s.get("backend")).isEqualTo("live");
        assertThat(((java.util.Map<?, ?>) s.get("import_complet")).get("status")).isEqualTo("DONE");
        assertThat(((java.util.Map<?, ?>) s.get("index")).get("present")).isEqualTo(false);
        @SuppressWarnings("unchecked")
        List<Object> alerts = (List<Object>) s.get("alertes");
        assertThat(alerts).doesNotContain("synchro_ancienne", "tranche_failed");

        long runId = store.createRun("DELTA");
        jdbc.update("INSERT INTO alex_mcp_judilibre.slice (run_id, jurisdiction, mode, date_start, date_end, status, "
                + "updated_at) VALUES (?, 'cc', 'update', '2026-01-01', '2026-01-02', 'FAILED', now() - interval "
                + "'2 days')", runId);
        assertThat(String.valueOf(status.status().get("alertes"))).contains("tranche_failed");
        assertThat(status.status().get("ok")).isEqualTo(false);
        jdbc.update("DELETE FROM alex_mcp_judilibre.slice WHERE run_id = ?", runId);
        store.setRunStatus(runId, "DONE", null);
    }

    @Test
    @Order(11)
    void pasDeDoublonNiDeLigneOrpheline() {
        assertThat(jdbc.queryForObject("SELECT count(*) - count(DISTINCT id) FROM alex_mcp_judilibre.decision", Long.class))
                .isZero();
        List<String> runs = new ArrayList<>(jdbc.queryForList("SELECT status FROM alex_mcp_judilibre.run WHERE status = "
                + "'RUNNING'", String.class));
        assertThat(runs).as("aucun passage resté RUNNING").isEmpty();
    }
}
