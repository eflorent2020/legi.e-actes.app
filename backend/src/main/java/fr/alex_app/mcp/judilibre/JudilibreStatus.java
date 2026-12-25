package fr.alex_app.mcp.judilibre;

import static fr.alex_app.mcp.judilibre.JudilibreTables.DECISION;
import static fr.alex_app.mcp.judilibre.JudilibreTables.QUOTA_USAGE;
import static fr.alex_app.mcp.judilibre.JudilibreTables.RUN;
import static fr.alex_app.mcp.judilibre.JudilibreTables.SLICE;
import static fr.alex_app.mcp.judilibre.JudilibreTables.STATS_SNAPSHOT;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.ObjectMapper;

/**
 * L'état de la copie JUDILIBRE (route GET /judilibre-copie/status, indicateur de santé judilibreCopie ;
 * docs/JUDILIBRE-importer.md §11). Lit Postgres (et l'alias ES) seulement : aucun appel à PISTE.
 */
public class JudilibreStatus {

    static final Duration SYNC_ALERT = Duration.ofHours(36);
    static final Duration SLICE_ALERT = Duration.ofHours(24);
    static final Duration PAUSE_ALERT = Duration.ofHours(24);

    private final JdbcTemplate jdbc;
    private final JudilibreStore store;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final String backend;
    /** Documents de l'index ES JUDILIBRE, ou null s'il n'existe pas (phase A : jamais). */
    private final Supplier<Long> indexDocuments;
    /** Bloc shadow : mesures de la version de traduction courante et verdict (ShadowReport). */
    private final Supplier<Map<String, Object>> shadow;

    public JudilibreStatus(JdbcTemplate jdbc, JudilibreStore store, ObjectMapper mapper, Clock clock, String backend,
            Supplier<Long> indexDocuments) {
        this(jdbc, store, mapper, clock, backend, indexDocuments,
                () -> Map.of("actif", false, "valide", "non mesuré", "categories", Map.of()));
    }

    public JudilibreStatus(JdbcTemplate jdbc, JudilibreStore store, ObjectMapper mapper, Clock clock, String backend,
            Supplier<Long> indexDocuments, Supplier<Map<String, Object>> shadow) {
        this.shadow = shadow;
        this.jdbc = jdbc;
        this.store = store;
        this.mapper = mapper;
        this.clock = clock;
        this.backend = backend;
        this.indexDocuments = indexDocuments;
    }

    /** Le document de statut. */
    public Map<String, Object> status() {
        Instant now = clock.instant();
        JudilibreStore.SyncState s = store.state();
        List<String> alerts = new ArrayList<>();
        Map<String, Object> out = new LinkedHashMap<>();
        long decisions = decisions();

        Map<String, Object> copie = new LinkedHashMap<>();
        copie.put("decisions", decisions);
        copie.put("derniere_synchro", s.lastDeltaOkAt());
        copie.put("historique_jusqu_a", s.historyDate());
        Map<String, Object> pause = new LinkedHashMap<>();
        for (Scope scope : Scope.values()) {
            Instant until = s.pausedUntil(scope);
            if (until != null && now.isBefore(until)) {
                pause.put(scope.db(), Map.of("jusqu_a", until, "raison", String.valueOf(s.pausedReason(scope))));
                if (pausedSince(scope).map(t -> t.isBefore(now.minus(PAUSE_ALERT))).orElse(false)) {
                    alerts.add("pause_longue");
                }
            } else {
                pause.put(scope.db(), null);
            }
        }
        copie.put("pause", pause);
        Instant reference = s.lastDeltaOkAt() != null ? s.lastDeltaOkAt() : s.historyDate();
        if (reference != null && reference.isBefore(now.minus(SYNC_ALERT))) {
            alerts.add("synchro_ancienne");
        }

        Map<String, Object> controle = control();
        if (Boolean.TRUE.equals(controle.remove("non_resolu"))) {
            alerts.add("ecart_controle");
        }

        Map<String, Object> full = fullImport();
        if (jdbc.queryForObject("SELECT count(*) FROM " + SLICE + " WHERE status = 'FAILED' AND updated_at < ?",
                Long.class, JudilibreStore.utc(now.minus(SLICE_ALERT))) > 0) {
            alerts.add("tranche_failed");
        }

        Map<String, Object> index = new LinkedHashMap<>();
        Long docs = indexDocuments.get();
        index.put("present", docs != null);
        if (docs != null) {
            index.put("documents", docs);
            if (decisions > 0 && Math.abs(docs - decisions) > decisions / 1000) {
                alerts.add("index_desynchronise");
            }
        }

        out.put("ok", alerts.isEmpty());
        out.put("alertes", List.copyOf(new java.util.LinkedHashSet<>(alerts)));
        out.put("backend", backend);
        out.put("copie", copie);
        out.put("controle", controle);
        out.put("quota_jour", quota());
        out.put("import_complet", full);
        out.put("index", index);
        out.put("shadow", shadow.get());
        return out;
    }

    /** Estimation Postgres au-delà de 100 000 (le statut est lu par la sonde de santé : pas de count(*) massif). */
    private long decisions() {
        Long estimate = jdbc.queryForObject("SELECT GREATEST(reltuples, 0)::bigint FROM pg_class WHERE oid = '"
                + DECISION + "'::regclass", Long.class);
        if (estimate != null && estimate > 100_000) {
            return estimate;
        }
        return jdbc.queryForObject("SELECT count(*) FROM " + DECISION, Long.class);
    }

    private java.util.Optional<Instant> pausedSince(Scope scope) {
        List<Timestamp> t = jdbc.queryForList("SELECT min(started_at) FROM " + RUN + " WHERE status = 'PAUSED' AND kind = ? "
                + "AND id >= COALESCE((SELECT max(id) FROM " + RUN + " WHERE kind = ? AND status = 'DONE'), 0)",
                Timestamp.class, scope == Scope.FULL ? "FULL" : "DELTA", scope == Scope.FULL ? "FULL" : "DELTA");
        return t.isEmpty() || t.getFirst() == null ? java.util.Optional.empty()
                : java.util.Optional.of(t.getFirst().toInstant());
    }

    /** Le dernier contrôle et ses écarts ; « non_resolu » si un écart était déjà là au contrôle précédent. */
    private Map<String, Object> control() {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Timestamp> checks = jdbc.queryForList("SELECT DISTINCT checked_at FROM " + STATS_SNAPSHOT
                + " ORDER BY checked_at DESC LIMIT 2", Timestamp.class);
        out.put("date", checks.isEmpty() ? null : checks.getFirst().toInstant());
        List<Map<String, Object>> ecarts = new ArrayList<>();
        Set<String> last = new HashSet<>();
        if (!checks.isEmpty()) {
            jdbc.query("SELECT jurisdiction, year, remote_count, local_count, tolerance FROM " + STATS_SNAPSHOT
                    + " WHERE checked_at = ? AND year > 0 AND abs(remote_count - local_count) > tolerance "
                    + "ORDER BY jurisdiction, year", rs -> {
                        Map<String, Object> e = new LinkedHashMap<>();
                        e.put("jurisdiction", rs.getString(1));
                        e.put("year", rs.getInt(2));
                        e.put("remote", rs.getInt(3));
                        e.put("local", rs.getInt(4));
                        e.put("tolerance", rs.getInt(5));
                        ecarts.add(e);
                        last.add(rs.getString(1) + rs.getInt(2));
                    }, checks.getFirst());
        }
        boolean unresolved = false;
        if (checks.size() == 2 && !last.isEmpty()) {
            List<String> previous = jdbc.queryForList("SELECT jurisdiction || year FROM " + STATS_SNAPSHOT
                    + " WHERE checked_at = ? AND year > 0 AND abs(remote_count - local_count) > tolerance",
                    String.class, checks.get(1));
            unresolved = previous.stream().anyMatch(last::contains);
        }
        out.put("ecarts", ecarts);
        out.put("non_resolu", unresolved);
        return out;
    }

    private Map<String, Object> quota() {
        Map<String, Object> out = new LinkedHashMap<>();
        jdbc.query("SELECT scope, calls, bytes, last_rate_limit::text FROM " + QUOTA_USAGE
                + " WHERE day = (now() AT TIME ZONE 'UTC')::date", rs -> {
                    Map<String, Object> q = new LinkedHashMap<>();
                    q.put("calls", rs.getLong(2));
                    q.put("bytes", rs.getLong(3));
                    String rl = rs.getString(4);
                    q.put("rate_limit", rl == null ? null : mapper.readTree(rl));
                    out.put(rs.getString(1), q);
                });
        return out;
    }

    private Map<String, Object> fullImport() {
        Map<String, Object> out = new LinkedHashMap<>();
        var run = store.unfinished("FULL").or(() -> store.lastDone("FULL"));
        if (run.isEmpty()) {
            out.put("status", null);
            return out;
        }
        out.put("run", run.get().id());
        out.put("status", run.get().status());
        out.put("depuis", run.get().startedAt());
        out.put("tranches", store.sliceCounts(run.get().id()));
        return out;
    }
}
