package app.eactes.legi.judilibre;

import static app.eactes.legi.judilibre.JudilibreTables.DECISION;
import static app.eactes.legi.judilibre.JudilibreTables.HISTORY;
import static app.eactes.legi.judilibre.JudilibreTables.QUOTA_USAGE;
import static app.eactes.legi.judilibre.JudilibreTables.RUN;
import static app.eactes.legi.judilibre.JudilibreTables.SLICE;
import static app.eactes.legi.judilibre.JudilibreTables.STATS_SNAPSHOT;
import static app.eactes.legi.judilibre.JudilibreTables.SYNC_STATE;
import static app.eactes.legi.judilibre.JudilibreTables.TAXONOMY;
import static app.eactes.legi.judilibre.JudilibreTables.TOMBSTONE;

import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Les écritures et lectures de la copie JUDILIBRE en base (schéma judilibre, docs/JUDILIBRE-importer.md §5).
 *
 * Règles d'écriture, communes à l'import complet, au delta et au rejeu :
 * <ul>
 * <li>jamais de régression : une ligne n'est réécrite que si la version reçue n'est pas plus ancienne ;</li>
 * <li>jamais de résurrection : une décision dont la pierre tombale est postérieure à la récupération du lot n'est
 *     pas insérée ; une republication plus récente que la pierre tombale la retire ;</li>
 * <li>suppression : DELETE + pierre tombale dans la même transaction (+ outbox si l'index est activé).</li>
 * </ul>
 */
public class JudilibreStore {

    /** Un passage (alex_mcp_judilibre.run). */
    public record Run(long id, String kind, String status, Instant startedAt) {
    }

    /** Une tranche d'un passage par /scan. */
    public record Slice(long runId, String jurisdiction, String mode, LocalDate dateStart, LocalDate dateEnd,
            String status, String nextBatch, Integer expected, int received) {

        public String label() {
            return jurisdiction + " " + mode + " " + dateStart + "…" + dateEnd;
        }
    }

    /** Une opération de /transactionalhistory. */
    public record HistoryOp(String id, String action, Instant at) {
    }

    /** L'état de la synchronisation (alex_mcp_judilibre.sync_state, une ligne). */
    public record SyncState(Instant historyDate, Instant lastDeltaOkAt, Long lastFullRunId, Instant lastCheckAt,
            Instant fullPausedUntil, String fullPausedReason, Instant deltaPausedUntil, String deltaPausedReason) {

        public Instant pausedUntil(Scope scope) {
            return scope == Scope.FULL ? fullPausedUntil : deltaPausedUntil;
        }

        public String pausedReason(Scope scope) {
            return scope == Scope.FULL ? fullPausedReason : deltaPausedReason;
        }
    }

    /** Une entrée de taxonomie. */
    public record Taxon(String id, String contextValue, String key, String value) {
    }

    private static final String COLUMNS = "id, jurisdiction, location, chamber, formation, type, solution, "
            + "solution_alt, publication, themes, number, numbers, ecli, portalis, nac, source, decision_date, "
            + "update_date, update_datetime, particular_interest, partial, to_be_deleted, file_types, summary, text, "
            + "doc, fetched_at, seen_run_id";

    private static final String UPSERT = "INSERT INTO " + DECISION + " AS d (" + COLUMNS + ") SELECT "
            + "CAST(? AS text), CAST(? AS text), CAST(? AS text), CAST(? AS text), CAST(? AS text), CAST(? AS text), "
            + "CAST(? AS text), CAST(? AS text), CAST(? AS text[]), CAST(? AS text[]), CAST(? AS text), "
            + "CAST(? AS text[]), CAST(? AS text), CAST(? AS text), CAST(? AS text), CAST(? AS text), "
            + "CAST(? AS date), CAST(? AS date), CAST(? AS timestamptz), CAST(? AS boolean), CAST(? AS boolean), "
            + "CAST(? AS boolean), CAST(? AS text[]), CAST(? AS text), CAST(? AS text), CAST(? AS jsonb), "
            + "CAST(? AS timestamptz), CAST(? AS bigint) "
            + "WHERE NOT EXISTS (SELECT 1 FROM " + TOMBSTONE + " t WHERE t.id = CAST(? AS text) "
            + "AND t.deleted_at > CAST(? AS timestamptz)) "
            + "ON CONFLICT (id) DO UPDATE SET jurisdiction = EXCLUDED.jurisdiction, location = EXCLUDED.location, "
            + "chamber = EXCLUDED.chamber, formation = EXCLUDED.formation, type = EXCLUDED.type, "
            + "solution = EXCLUDED.solution, solution_alt = EXCLUDED.solution_alt, publication = EXCLUDED.publication, "
            + "themes = EXCLUDED.themes, number = EXCLUDED.number, numbers = EXCLUDED.numbers, ecli = EXCLUDED.ecli, "
            + "portalis = EXCLUDED.portalis, nac = EXCLUDED.nac, source = EXCLUDED.source, "
            + "decision_date = EXCLUDED.decision_date, update_date = EXCLUDED.update_date, "
            + "update_datetime = EXCLUDED.update_datetime, particular_interest = EXCLUDED.particular_interest, "
            + "partial = EXCLUDED.partial, to_be_deleted = EXCLUDED.to_be_deleted, file_types = EXCLUDED.file_types, "
            + "summary = EXCLUDED.summary, text = EXCLUDED.text, doc = EXCLUDED.doc, fetched_at = EXCLUDED.fetched_at, "
            + "seen_run_id = COALESCE(EXCLUDED.seen_run_id, d.seen_run_id) "
            + "WHERE d.update_datetime IS NULL OR EXCLUDED.update_datetime >= d.update_datetime";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final boolean outbox;

    /** @param outbox alimenter search_outbox (kind judilibre) : seulement quand l'index ES est activé */
    public JudilibreStore(JdbcTemplate jdbc, TransactionTemplate tx, boolean outbox) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.outbox = outbox;
    }

    // ------------------------------------------------------------------ passages

    public long createRun(String kind) {
        return jdbc.queryForObject("INSERT INTO " + RUN + " (kind, status) VALUES (?, 'RUNNING') RETURNING id",
                Long.class, kind);
    }

    public void setRunStatus(long id, String status, String error) {
        boolean ends = "DONE".equals(status) || "FAILED".equals(status);
        jdbc.update("UPDATE " + RUN + " SET status = ?, error = ?, finished_at = "
                + (ends ? "now()" : "NULL") + " WHERE id = ?", status, error, id);
    }

    public void addRunCounts(long id, int created, int updated, int deleted) {
        jdbc.update("UPDATE " + RUN + " SET created = created + ?, updated = updated + ?, deleted = deleted + ? "
                + "WHERE id = ?", created, updated, deleted, id);
    }

    public void addRunUsage(long id, long calls, long bytes) {
        jdbc.update("UPDATE " + RUN + " SET calls = calls + ?, bytes = bytes + ? WHERE id = ?", calls, bytes, id);
    }

    /** Le dernier passage du genre qui n'est pas terminé (RUNNING, PAUSED ou FAILED). */
    public Optional<Run> unfinished(String kind) {
        return jdbc.query("SELECT id, kind, status, started_at FROM " + RUN
                + " WHERE kind = ? AND status <> 'DONE' ORDER BY id DESC LIMIT 1", RUN_MAPPER, kind).stream()
                .findFirst();
    }

    public Optional<Run> lastDone(String kind) {
        return jdbc.query("SELECT id, kind, status, started_at FROM " + RUN
                + " WHERE kind = ? AND status = 'DONE' ORDER BY id DESC LIMIT 1", RUN_MAPPER, kind).stream()
                .findFirst();
    }

    public Optional<Run> run(long id) {
        return jdbc.query("SELECT id, kind, status, started_at FROM " + RUN + " WHERE id = ?", RUN_MAPPER, id)
                .stream().findFirst();
    }

    private static final org.springframework.jdbc.core.RowMapper<Run> RUN_MAPPER = (rs, i) -> new Run(rs.getLong(1),
            rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant());

    // ------------------------------------------------------------------ tranches

    public void insertSlices(List<Slice> slices) {
        jdbc.batchUpdate("INSERT INTO " + SLICE + " (run_id, jurisdiction, mode, date_start, date_end, status) "
                + "VALUES (?, ?, ?, ?, ?, 'PENDING') ON CONFLICT DO NOTHING", slices, 500, (ps, s) -> {
                    ps.setLong(1, s.runId());
                    ps.setString(2, s.jurisdiction());
                    ps.setString(3, s.mode());
                    ps.setObject(4, s.dateStart());
                    ps.setObject(5, s.dateEnd());
                });
    }

    /** Les tranches non terminées du passage, dans l'ordre de traitement fourni par l'appelant (tri SQL stable). */
    public List<Slice> slices(long runId) {
        return jdbc.query("SELECT run_id, jurisdiction, mode, date_start, date_end, status, next_batch, expected, "
                + "received FROM " + SLICE + " WHERE run_id = ? ORDER BY jurisdiction, date_start DESC",
                (rs, i) -> new Slice(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class), rs.getString(6),
                        rs.getString(7), (Integer) rs.getObject(8), rs.getInt(9)), runId);
    }

    public void setSliceStatus(Slice s, String status, String error) {
        jdbc.update("UPDATE " + SLICE + " SET status = ?, error = ?, updated_at = now() WHERE run_id = ? AND "
                + "jurisdiction = ? AND mode = ? AND date_start = ?", status, error, s.runId(), s.jurisdiction(),
                s.mode(), s.dateStart());
    }

    public Map<String, Integer> sliceCounts(long runId) {
        Map<String, Integer> out = new HashMap<>();
        jdbc.query("SELECT status, count(*) FROM " + SLICE + " WHERE run_id = ? GROUP BY status",
                rs -> {
                    out.put(rs.getString(1), rs.getInt(2));
                }, runId);
        return out;
    }

    // ------------------------------------------------------------------ décisions

    /**
     * Un lot, en une transaction : upsert selon les règles d'écriture, {@code seen_run_id} posé même sur les
     * lignes non réécrites, pierres tombales retirées par une republication, et — pour une tranche — curseur et
     * compte du lot enregistrés.
     *
     * @return le nombre de lignes écrites (insérées ou réécrites)
     */
    public int applyBatch(List<DecisionRow> rows, Instant fetchedAt, Long seenRunId, Slice slice, String nextBatch,
            Integer expected) {
        return tx.execute(status -> {
            int written = upsert(rows, fetchedAt, seenRunId);
            List<String> ids = rows.stream().map(DecisionRow::id).toList();
            if (seenRunId != null && !ids.isEmpty()) {
                jdbc.update(con -> {
                    PreparedStatement ps = con.prepareStatement(
                            "UPDATE " + DECISION + " SET seen_run_id = ? WHERE id = ANY (?)");
                    ps.setLong(1, seenRunId);
                    ps.setArray(2, con.createArrayOf("text", ids.toArray()));
                    return ps;
                });
            }
            if (!ids.isEmpty()) {
                jdbc.update(con -> {
                    PreparedStatement ps = con.prepareStatement("DELETE FROM " + TOMBSTONE + " t WHERE t.id = ANY (?) "
                            + "AND t.deleted_at < ? AND EXISTS (SELECT 1 FROM " + DECISION + " d WHERE d.id = t.id)");
                    ps.setArray(1, con.createArrayOf("text", ids.toArray()));
                    ps.setObject(2, utc(fetchedAt));
                    return ps;
                });
                enqueue(ids);
            }
            if (slice != null) {
                jdbc.update("UPDATE " + SLICE + " SET next_batch = ?, received = received + ?, "
                        + "expected = COALESCE(expected, ?), status = 'RUNNING', error = NULL, updated_at = now() "
                        + "WHERE run_id = ? AND jurisdiction = ? AND mode = ? AND date_start = ?", nextBatch,
                        rows.size(), expected, slice.runId(), slice.jurisdiction(), slice.mode(), slice.dateStart());
            }
            return written;
        });
    }

    private int upsert(List<DecisionRow> rows, Instant fetchedAt, Long seenRunId) {
        if (rows.isEmpty()) {
            return 0;
        }
        int[] counts = jdbc.batchUpdate(UPSERT, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                DecisionRow r = rows.get(i);
                int c = 1;
                ps.setString(c++, r.id());
                ps.setString(c++, r.jurisdiction());
                ps.setString(c++, r.location());
                ps.setString(c++, r.chamber());
                ps.setString(c++, r.formation());
                ps.setString(c++, r.type());
                ps.setString(c++, r.solution());
                ps.setString(c++, r.solutionAlt());
                ps.setArray(c++, array(ps, r.publication()));
                ps.setArray(c++, array(ps, r.themes()));
                ps.setString(c++, r.number());
                ps.setArray(c++, array(ps, r.numbers()));
                ps.setString(c++, r.ecli());
                ps.setString(c++, r.portalis());
                ps.setString(c++, r.nac());
                ps.setString(c++, r.source());
                ps.setObject(c++, r.decisionDate());
                ps.setObject(c++, r.updateDate());
                ps.setObject(c++, r.version() == null ? null : utc(r.version()));
                ps.setBoolean(c++, r.particularInterest());
                ps.setBoolean(c++, r.partial());
                ps.setBoolean(c++, r.toBeDeleted());
                ps.setArray(c++, array(ps, r.fileTypes()));
                ps.setString(c++, r.summary());
                ps.setString(c++, r.text());
                ps.setString(c++, r.doc());
                ps.setObject(c++, utc(fetchedAt));
                if (seenRunId == null) {
                    ps.setNull(c++, java.sql.Types.BIGINT);
                } else {
                    ps.setLong(c++, seenRunId);
                }
                ps.setString(c++, r.id());
                ps.setObject(c, utc(fetchedAt));
            }

            @Override
            public int getBatchSize() {
                return rows.size();
            }
        });
        int written = 0;
        for (int n : counts) {
            written += n > 0 || n == java.sql.Statement.SUCCESS_NO_INFO ? 1 : 0;
        }
        return written;
    }

    /** Suppression par JUDILIBRE : DELETE + pierre tombale (la plus récente gagne), en une transaction. */
    public boolean delete(String id, Instant at) {
        Boolean existed = tx.execute(status -> {
            int n = jdbc.update("DELETE FROM " + DECISION + " WHERE id = ?", id);
            jdbc.update("INSERT INTO " + TOMBSTONE + " (id, deleted_at) VALUES (?, ?) ON CONFLICT (id) DO UPDATE "
                    + "SET deleted_at = GREATEST(" + TOMBSTONE + ".deleted_at, EXCLUDED.deleted_at)", id, utc(at));
            enqueue(List.of(id));
            return n > 0;
        });
        return Boolean.TRUE.equals(existed);
    }

    /**
     * Mark-and-sweep : supprime les décisions non vues par le passage et récupérées avant son début (celles que
     * le delta a créées pendant le passage sont gardées), éventuellement limité à une juridiction et une période
     * de decision_date. Chaque décision supprimée reçoit une pierre tombale.
     *
     * @return les ids supprimés
     */
    public List<String> sweep(long runId, Instant runStarted, String jurisdiction, LocalDate from, LocalDate to) {
        StringBuilder where = new StringBuilder("(seen_run_id IS DISTINCT FROM ?) AND fetched_at < ?");
        List<Object> args = new ArrayList<>(List.of(runId, utc(runStarted)));
        if (jurisdiction != null) {
            where.append(" AND jurisdiction = ?");
            args.add(jurisdiction);
        }
        if (from != null) {
            where.append(" AND decision_date >= ? AND decision_date <= ?");
            args.add(from);
            args.add(to);
        }
        List<String> ids = jdbc.queryForList("SELECT id FROM " + DECISION + " WHERE " + where, String.class,
                args.toArray());
        Instant now = Instant.now();
        for (String id : ids) {
            delete(id, now);
        }
        return ids;
    }

    /** Applique les pierres tombales : supprime toute décision récupérée avant sa suppression (après un rejeu). */
    public int applyTombstones() {
        List<String> ids = jdbc.queryForList("DELETE FROM " + DECISION + " d USING " + TOMBSTONE
                + " t WHERE t.id = d.id AND t.deleted_at >= d.fetched_at RETURNING d.id", String.class);
        enqueue(ids);
        return ids.size();
    }

    public long tombstones() {
        return jdbc.queryForObject("SELECT count(*) FROM " + TOMBSTONE, Long.class);
    }

    public long decisions() {
        return jdbc.queryForObject("SELECT count(*) FROM " + DECISION, Long.class);
    }

    /** Comptes locaux par année de decision_date (0 : date absente) pour une juridiction. */
    public Map<Integer, Integer> localCounts(String jurisdiction, boolean countToBeDeleted) {
        Map<Integer, Integer> out = new HashMap<>();
        jdbc.query("SELECT COALESCE(extract(year FROM decision_date)::int, 0), count(*) FROM " + DECISION
                + " WHERE jurisdiction = ?" + (countToBeDeleted ? "" : " AND NOT to_be_deleted")
                + " GROUP BY 1", rs -> {
                    out.put(rs.getInt(1), rs.getInt(2));
                }, jurisdiction);
        return out;
    }

    private void enqueue(List<String> ids) {
        if (!outbox || ids.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("INSERT INTO search_outbox (doc_id, kind) VALUES (?, '" + JudilibreTables.OUTBOX_KIND
                + "') ON CONFLICT (doc_id) DO UPDATE SET enqueued_at = clock_timestamp()", ids, 500,
                (ps, id) -> ps.setString(1, id));
    }

    // ------------------------------------------------------------------ historique

    public void insertHistory(List<HistoryOp> ops) {
        jdbc.batchUpdate("INSERT INTO " + HISTORY + " (id, action, at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                ops, 500, (ps, op) -> {
                    ps.setString(1, op.id());
                    ps.setString(2, op.action());
                    ps.setObject(3, utc(op.at()));
                });
    }

    /** Les opérations non appliquées, réduites à la dernière par id, de la plus ancienne à la plus récente. */
    public List<HistoryOp> pendingOps() {
        return jdbc.query("SELECT id, action, at FROM (SELECT DISTINCT ON (id) id, action, at FROM " + HISTORY
                + " WHERE NOT applied ORDER BY id, at DESC, action) x ORDER BY at, id",
                (rs, i) -> new HistoryOp(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()));
    }

    /** Marque appliquées les opérations de ces ids jusqu'à {@code upTo} et avance history_date, en une transaction. */
    public void markApplied(List<String> ids, Instant upTo) {
        tx.executeWithoutResult(status -> {
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "UPDATE " + HISTORY + " SET applied = true WHERE id = ANY (?) AND at <= ?");
                ps.setArray(1, con.createArrayOf("text", ids.toArray()));
                ps.setObject(2, utc(upTo));
                return ps;
            });
            jdbc.update("UPDATE " + SYNC_STATE + " SET history_date = GREATEST(COALESCE(history_date, ?), ?)",
                    utc(upTo), utc(upTo));
        });
    }

    // ------------------------------------------------------------------ état

    public SyncState state() {
        return jdbc.queryForObject("SELECT history_date, last_delta_ok_at, last_full_run_id, last_check_at, "
                + "full_paused_until, full_paused_reason, delta_paused_until, delta_paused_reason FROM " + SYNC_STATE,
                (rs, i) -> new SyncState(inst(rs.getTimestamp(1)), inst(rs.getTimestamp(2)),
                        (Long) rs.getObject(3), inst(rs.getTimestamp(4)), inst(rs.getTimestamp(5)), rs.getString(6),
                        inst(rs.getTimestamp(7)), rs.getString(8)));
    }

    public void initHistoryDate(Instant at) {
        jdbc.update("UPDATE " + SYNC_STATE + " SET history_date = ? WHERE history_date IS NULL", utc(at));
    }

    public void setHistoryDate(Instant at) {
        jdbc.update("UPDATE " + SYNC_STATE + " SET history_date = ?", utc(at));
    }

    public void deltaOk(Instant at) {
        jdbc.update("UPDATE " + SYNC_STATE + " SET last_delta_ok_at = ?", utc(at));
    }

    public void fullDone(long runId) {
        jdbc.update("UPDATE " + SYNC_STATE + " SET last_full_run_id = ?", runId);
    }

    public void checked(Instant at) {
        jdbc.update("UPDATE " + SYNC_STATE + " SET last_check_at = ?", utc(at));
    }

    public void pause(Scope scope, Instant until, String reason) {
        String p = scope.db();
        jdbc.update("UPDATE " + SYNC_STATE + " SET " + p + "_paused_until = ?, " + p + "_paused_reason = ?",
                utc(until), reason);
    }

    public void clearPause(Scope scope) {
        String p = scope.db();
        jdbc.update("UPDATE " + SYNC_STATE + " SET " + p + "_paused_until = NULL, " + p + "_paused_reason = NULL");
    }

    // ------------------------------------------------------------------ quota

    public void recordUsage(Scope scope, long bytes, String rateLimit) {
        jdbc.update("INSERT INTO " + QUOTA_USAGE + " (day, scope, calls, bytes, last_rate_limit) "
                + "VALUES ((now() AT TIME ZONE 'UTC')::date, ?, 1, ?, CAST(? AS jsonb)) ON CONFLICT (day, scope) "
                + "DO UPDATE SET calls = " + QUOTA_USAGE + ".calls + 1, bytes = " + QUOTA_USAGE + ".bytes + EXCLUDED.bytes, "
                + "last_rate_limit = COALESCE(EXCLUDED.last_rate_limit, " + QUOTA_USAGE + ".last_rate_limit)",
                scope.db(), bytes, jsonOrNull(rateLimit));
    }

    /** {calls, bytes} du jour UTC pour la commande. */
    public long[] usage(Scope scope, LocalDate day) {
        List<long[]> r = jdbc.query("SELECT calls, bytes FROM " + QUOTA_USAGE + " WHERE day = ? AND scope = ?",
                (rs, i) -> new long[] { rs.getLong(1), rs.getLong(2) }, day, scope.db());
        return r.isEmpty() ? new long[2] : r.getFirst();
    }

    private static String jsonOrNull(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String h = header.strip();
        return h.startsWith("[") || h.startsWith("{") ? h : null;
    }

    // ------------------------------------------------------------------ contrôle et taxonomie

    public void snapshot(Instant at, String jurisdiction, int year, int remote, int local, int tolerance) {
        jdbc.update("INSERT INTO " + STATS_SNAPSHOT + " (checked_at, jurisdiction, year, remote_count, local_count, "
                + "tolerance) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", utc(at), jurisdiction, year, remote,
                local, tolerance);
    }

    public void replaceTaxonomy(List<Taxon> taxa) {
        tx.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM " + TAXONOMY);
            jdbc.batchUpdate("INSERT INTO " + TAXONOMY + " (id, context_value, key, value) VALUES (?, ?, ?, ?) "
                    + "ON CONFLICT DO NOTHING", taxa, 1000, (ps, t) -> {
                        ps.setString(1, t.id());
                        ps.setString(2, t.contextValue());
                        ps.setString(3, t.key());
                        ps.setString(4, t.value());
                    });
        });
    }

    // ------------------------------------------------------------------ outils

    private static Array array(PreparedStatement ps, List<String> values) throws SQLException {
        return ps.getConnection().createArrayOf("text", values.toArray());
    }

    static OffsetDateTime utc(Instant i) {
        return i.atOffset(ZoneOffset.UTC);
    }

    private static Instant inst(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
