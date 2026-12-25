package fr.alex_app.mcp.judilibre.local;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The {@code shadow} block of GET /judilibre-copie/status: the measurements of the current translation
 * version, per category, and the verdict {@code valide} (docs/JUDILIBRE-importer.md §11). The rates use the
 * {@code compared} requests only. {@code valide} is null (not measured) until the decision and texte
 * categories have their minimum sample: without traffic, nothing is validated.
 */
public final class ShadowReport {

    /** A category's criterion: the measured rate, its threshold, the minimum sample of comparisons. */
    record Criterion(String rate, double threshold, boolean atLeast, long minimum) {
    }

    static final Map<String, Criterion> CRITERIA = new LinkedHashMap<>();
    static {
        CRITERIA.put("decision", new Criterion("présente localement", 0.999, true, 200));
        CRITERIA.put("numero", new Criterion("même premier id", 0.99, true, 50));
        CRITERIA.put("filtres", new Criterion("même total", 0.99, true, 100));
        CRITERIA.put("visa", new Criterion("recouvrement moyen", 0.8, true, 50));
        CRITERIA.put("texte", new Criterion("recouvrement moyen", 0.7, true, 200));
    }
    /** Must be measured for the verdict to be anything but null. */
    static final List<String> REQUIRED = List.of("decision", "texte");
    static final double MAX_NOT_SYNCED = 0.005;
    static final double MAX_DROPPED = 0.01;
    static final double MAX_LOCAL_ERRORS = 0.001;

    private ShadowReport() {
    }

    /** Sums of one category over the current version. */
    record Sums(long requests, long compared, long dropped, long liveErrors, long liveErrorsLocalOk, long liveRejected,
            long localStale, long pendingSync, long liveIds, long notSynced, long localErrors, double overlapSum,
            long firstEqual, long totalEqual, long found) {

        double rate(String category) {
            if (compared == 0) {
                return 0;
            }
            return switch (category) {
                case "decision" -> (double) found / compared;
                case "numero" -> (double) firstEqual / compared;
                case "filtres" -> (double) totalEqual / compared;
                default -> overlapSum / compared;
            };
        }
    }

    public static Map<String, Object> of(JdbcTemplate jdbc, String backend) {
        Map<String, Sums> sums = new LinkedHashMap<>();
        jdbc.query("""
                SELECT category, sum(requests), sum(compared), sum(dropped), sum(live_errors), sum(live_errors_local_ok),
                       sum(live_rejected), sum(local_stale), sum(pending_sync), sum(live_ids), sum(not_synced),
                       sum(local_errors), sum(overlap_sum), sum(first_equal), sum(total_equal), sum(found)
                FROM alex_mcp_judilibre.shadow_daily WHERE translation_version = ? GROUP BY category""", rs -> {
            sums.put(rs.getString(1), new Sums(rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6),
                    rs.getLong(7), rs.getLong(8), rs.getLong(9), rs.getLong(10), rs.getLong(11), rs.getLong(12),
                    rs.getDouble(13), rs.getLong(14), rs.getLong(15), rs.getLong(16)));
        }, SearchTranslation.VERSION);
        Map<String, Object> days = jdbc.queryForMap(
                "SELECT min(day)::text AS depuis, count(DISTINCT day) AS jours FROM alex_mcp_judilibre.shadow_daily WHERE translation_version = ?",
                SearchTranslation.VERSION);
        return verdict(sums, backend, days.get("depuis"), ((Number) days.get("jours")).intValue());
    }

    /** The block from the sums (pure function, tested). */
    static Map<String, Object> verdict(Map<String, Sums> sums, String backend, Object since, int days) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("actif", backend.equals("shadow"));
        out.put("version_traduction", SearchTranslation.VERSION);
        out.put("depuis", since);
        out.put("jours", days);
        Map<String, Object> categories = new LinkedHashMap<>();
        boolean allOk = true;
        boolean requiredMeasured = true;
        long requests = 0;
        long dropped = 0;
        long compared = 0;
        long localErrors = 0;
        long liveIds = 0;
        long notSynced = 0;
        for (Map.Entry<String, Criterion> e : CRITERIA.entrySet()) {
            String cat = e.getKey();
            Criterion crit = e.getValue();
            Sums s = sums.getOrDefault(cat, new Sums(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
            requests += s.requests();
            dropped += s.dropped();
            compared += s.compared();
            localErrors += s.localErrors();
            liveIds += s.liveIds();
            notSynced += s.notSynced();
            boolean measured = s.compared() >= crit.minimum();
            boolean ok = measured && s.rate(cat) >= crit.threshold();
            if (measured && !ok) {
                allOk = false;
            }
            if (!measured && REQUIRED.contains(cat)) {
                requiredMeasured = false;
            }
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("critere", crit.rate() + " ≥ " + crit.threshold());
            c.put("valeur", s.compared() == 0 ? null : round(s.rate(cat)));
            c.put("compared", s.compared());
            c.put("echantillon_minimal", crit.minimum());
            c.put("mesuree", measured);
            c.put("ok", measured ? ok : null);
            c.put("requetes", s.requests());
            c.put("exclues", Map.of("live_errors", s.liveErrors(), "live_errors_local_ok", s.liveErrorsLocalOk(),
                    "live_rejected", s.liveRejected(), "local_stale", s.localStale(), "pending_sync", s.pendingSync(),
                    "dropped", s.dropped()));
            c.put("local_errors", s.localErrors());
            categories.put(cat, c);
        }
        double notSyncedRate = liveIds == 0 ? 0 : (double) notSynced / liveIds;
        double droppedRate = requests == 0 ? 0 : (double) dropped / requests;
        double localErrorRate = compared + localErrors == 0 ? 0 : (double) localErrors / (compared + localErrors);
        boolean globalOk = notSyncedRate <= MAX_NOT_SYNCED && droppedRate <= MAX_DROPPED
                && localErrorRate <= MAX_LOCAL_ERRORS;
        out.put("valide", requiredMeasured ? (Boolean) (allOk && globalOk) : null);
        out.put("global", Map.of("not_synced", round(notSyncedRate), "dropped", round(droppedRate), "local_errors",
                round(localErrorRate), "ok", globalOk));
        out.put("categories", categories);
        return out;
    }

    private static double round(double v) {
        return Math.round(v * 10_000) / 10_000.0;
    }
}
