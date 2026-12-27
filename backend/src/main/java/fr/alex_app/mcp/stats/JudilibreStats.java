package fr.alex_app.mcp.stats;

import static fr.alex_app.mcp.judilibre.JudilibreTables.DECISION;
import static fr.alex_app.mcp.judilibre.JudilibreTables.STATS_SNAPSHOT;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;

import fr.alex_app.mcp.judilibre.JudilibreStore;
import fr.alex_app.mcp.judilibre.local.JudilibreBackend;

/**
 * Le bloc {@code judilibre} de {@code GET /stats} (docs/STATS.md §6) : le chiffre de la source qui répond,
 * sans aucun appel PISTE. {@code live}/{@code shadow} → dernier contrôle distant ({@code stats_snapshot}) ;
 * {@code local} → copie locale ({@code decision}, règle {@code to_be_deleted} des contrôles) ; ni contrôle
 * ni copie → bloc indisponible ({@code decisions null}), le frontend retombe sur son chiffre statique.
 */
public class JudilibreStats {

    private final JdbcTemplate jdbc;
    private final JudilibreStore store;
    private final JudilibreBackend backend;
    private final boolean countToBeDeleted;

    public JudilibreStats(JdbcTemplate jdbc, JudilibreStore store, JudilibreBackend backend, boolean countToBeDeleted) {
        this.jdbc = jdbc;
        this.store = store;
        this.backend = backend;
        this.countToBeDeleted = countToBeDeleted;
    }

    public Map<String, Object> block() {
        return backend == JudilibreBackend.LOCAL ? localCopy() : remoteControl();
    }

    /** Somme des {@code remote_count} du dernier contrôle par juridiction ; la date la plus récente fait foi. */
    private Map<String, Object> remoteControl() {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT s.jurisdiction AS j, sum(s.remote_count) AS n, "
                + "max(s.checked_at) AS checked FROM " + STATS_SNAPSHOT + " s JOIN (SELECT jurisdiction, "
                + "max(checked_at) AS mc FROM " + STATS_SNAPSHOT + " GROUP BY jurisdiction) x "
                + "ON x.jurisdiction = s.jurisdiction AND x.mc = s.checked_at GROUP BY s.jurisdiction ORDER BY n DESC");
        if (rows.isEmpty()) {
            return unavailable();
        }
        long total = 0;
        Instant reference = null;
        Map<String, Object> par = new LinkedHashMap<>();
        for (Map<String, Object> r : rows) {
            long n = ((Number) r.get("n")).longValue();
            total += n;
            par.put((String) r.get("j"), n);
            Instant checked = ((Timestamp) r.get("checked")).toInstant();
            if (reference == null || checked.isAfter(reference)) {
                reference = checked;
            }
        }
        return block(total, par, "controle_distant", reference);
    }

    private Map<String, Object> localCopy() {
        String where = countToBeDeleted ? "" : " WHERE NOT to_be_deleted";
        long total = jdbc.queryForObject("SELECT count(*) FROM " + DECISION + where, Long.class);
        Instant last = store.state().lastDeltaOkAt();
        if (total == 0 && last == null) {
            return unavailable();
        }
        Map<String, Object> par = new LinkedHashMap<>();
        jdbc.query("SELECT jurisdiction, count(*) AS n FROM " + DECISION + where
                + " GROUP BY jurisdiction ORDER BY n DESC", rs -> {
                    par.put(rs.getString(1), rs.getLong(2));
                });
        return block(total, par, "copie_locale", last);
    }

    private static Map<String, Object> block(long decisions, Map<String, Object> par, String source, Instant reference) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("decisions", decisions);
        out.put("par_juridiction", par);
        out.put("source", source);
        out.put("date_reference", reference);
        return out;
    }

    private static Map<String, Object> unavailable() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("decisions", null);
        out.put("par_juridiction", null);
        out.put("source", "indisponible");
        out.put("date_reference", null);
        return out;
    }
}
