package fr.alex_app.mcp.stats;

import static fr.alex_app.mcp.judilibre.JudilibreTables.STATS_SNAPSHOT;
import static fr.alex_app.mcp.judilibre.JudilibreTables.SYNC_STATE;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@code GET /stats} (docs/STATS.md) : tous les compteurs plateforme en une passe SQL, mis en cache mémoire.
 * Le cache n'est recalculé que quand un marqueur d'import change ({@code import_run} par jeu de données,
 * {@code sync_state} et {@code stats_snapshot} de la copie JUDILIBRE) — pas de TTL, pas de tâche de fond.
 * L'ETag est un hash stable des marqueurs ; {@code Last-Modified} le marqueur le plus récent.
 */
public class StatsService {

    /** La réponse figée entre deux imports : le corps, son ETag et sa date de fraîcheur. */
    public record Result(Map<String, Object> body, String etag, Instant lastModified) {
    }

    /** Les marqueurs de fraîcheur par jeu de données (null tant qu'aucun import DONE). */
    private record Markers(Instant legi, Instant capp, Instant cass, Instant judilibreSync, Instant judilibreCheck) {

        String key() {
            return "legi=" + epoch(legi) + ";capp=" + epoch(capp) + ";cass=" + epoch(cass)
                    + ";jsync=" + epoch(judilibreSync) + ";jcheck=" + epoch(judilibreCheck);
        }

        Instant latest() {
            Instant max = null;
            for (Instant i : new Instant[] { legi, capp, cass, judilibreSync, judilibreCheck }) {
                if (i != null && (max == null || i.isAfter(max))) {
                    max = i;
                }
            }
            return max;
        }

        private static long epoch(Instant i) {
            return i == null ? -1 : i.toEpochMilli();
        }
    }

    private final JdbcTemplate jdbc;
    private final JudilibreStats judilibre;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile Result cached;

    public StatsService(JdbcTemplate jdbc, JudilibreStats judilibre, Clock clock) {
        this.jdbc = jdbc;
        this.judilibre = judilibre;
        this.clock = clock;
    }

    /** Le résultat courant, recalculé seulement si un marqueur a changé (single-flight). */
    public Result current() {
        Markers m = markers();
        String etag = etag(m.key());
        Result c = cached;
        if (c != null && c.etag().equals(etag)) {
            return c;
        }
        lock.lock();
        try {
            c = cached;
            if (c != null && c.etag().equals(etag)) {
                return c;
            }
            Result r = new Result(compute(m), etag, m.latest());
            cached = r;
            return r;
        } finally {
            lock.unlock();
        }
    }

    private Markers markers() {
        Map<String, Instant> imports = new HashMap<>();
        jdbc.query("SELECT dataset, max(finished_at) FROM import_run WHERE status = 'DONE' GROUP BY dataset", rs -> {
            Timestamp t = rs.getTimestamp(2);
            imports.put(rs.getString(1), t == null ? null : t.toInstant());
        });
        Timestamp sync = jdbc.queryForObject("SELECT last_delta_ok_at FROM " + SYNC_STATE, Timestamp.class);
        Timestamp check = jdbc.queryForObject("SELECT max(checked_at) FROM " + STATS_SNAPSHOT, Timestamp.class);
        return new Markers(imports.get("LEGI"), imports.get("CAPP"), imports.get("CASS"),
                sync == null ? null : sync.toInstant(), check == null ? null : check.toInstant());
    }

    private Map<String, Object> compute(Markers m) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("genere_le", clock.instant());
        out.put("legifrance", legifrance(m.legi()));
        out.put("jurisprudence", jurisprudence(m));
        out.put("judilibre", judilibre.block());
        return out;
    }

    private Map<String, Object> legifrance(Instant dernierImport) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("articles", count("article"));
        b.put("articles_courants", count("article_courant"));
        b.put("textes", count("texte_version"));
        b.put("textes_courants", count("texte_courant"));
        b.put("codes", jdbc.queryForObject("SELECT count(*) FROM texte_courant WHERE nature = 'CODE'", Long.class));
        b.put("codes_en_vigueur", jdbc.queryForObject(
                "SELECT count(*) FROM texte_courant WHERE nature = 'CODE' AND fond = 'code_en_vigueur'", Long.class));
        b.put("sections", count("section_ta"));
        b.put("listes_versions", count("eli_version"));
        Map<String, Object> parNature = new LinkedHashMap<>();
        jdbc.query("SELECT COALESCE(nature, 'SANS_NATURE'), count(*) FROM texte_courant GROUP BY 1 ORDER BY 2 DESC",
                rs -> {
                    parNature.put(rs.getString(1), rs.getLong(2));
                });
        b.put("par_nature", parNature);
        b.put("dernier_import", dernierImport);
        return b;
    }

    private Map<String, Object> jurisprudence(Markers m) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("decisions", count("decision"));
        b.put("decisions_distinctes", jdbc.queryForObject("SELECT count(DISTINCT id) FROM decision", Long.class));
        b.put("cass", fond("cass", m.cass()));
        b.put("capp", fond("capp", m.capp()));
        return b;
    }

    private Map<String, Object> fond(String fond, Instant dernierImport) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("decisions", jdbc.queryForObject("SELECT count(*) FROM decision WHERE fond = ?", Long.class, fond));
        b.put("dernier_import", dernierImport);
        return b;
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private static String etag(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return "\"" + HexFormat.of().formatHex(hash).substring(0, 32) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }
}
