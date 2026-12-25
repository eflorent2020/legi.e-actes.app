package app.eactes.legi.judilibre.local;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The {@code shadow} mode's light comparison (docs/JUDILIBRE-importer.md §11): the live answer is served; after
 * that, on a dedicated pool with a bounded queue, the same request is computed locally — ids and total only —
 * and the outcome is aggregated in memory, then added to alex_mcp_judilibre.shadow_daily every minute and at shutdown.
 *
 * <p>Every request gets one outcome. Only {@code compared} enters the rates: a live error, a request the live
 * API rejects, a stale copy or a decision published since the last sync are counted apart, so a JUDILIBRE
 * outage lowers the number of comparisons, never the local copy's score. A local error counts against the copy.
 */
public class ShadowComparator implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ShadowComparator.class);
    /** Overlap below which a /search is kept in shadow_miss (with a missing decision). */
    static final double MISS = 0.5;
    static final int MISS_ROWS = 1000;

    /** What the comparison reads from the copy. */
    public interface Local {
        LocalJudilibreSource.Ids searchIds(Map<String, ?> query) throws Exception;

        /** The ids, among these, the copy holds. */
        Set<String> present(List<String> ids);

        /** The decision's update date in the copy, or null when absent. */
        String updateDate(String id);
    }

    /** When the copy was last synchronised, and whether it is too old to be compared. */
    public interface Freshness {
        Instant lastSync();

        boolean stale();
    }

    private final Local local;
    private final Freshness freshness;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final ThreadPoolExecutor pool;
    private final ScheduledExecutorService flusher;
    private final Map<ShadowCounters.Key, ShadowCounters> counters = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Object[]> misses = new ConcurrentLinkedQueue<>();

    /** @param jdbc null: nothing written (tests read {@link #snapshot()}) */
    public ShadowComparator(Local local, Freshness freshness, JdbcTemplate jdbc, ObjectMapper json, Clock clock,
            int threads, int queue) {
        this.local = local;
        this.freshness = freshness;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.pool = new ThreadPoolExecutor(threads, threads, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(queue),
                r -> {
                    Thread t = new Thread(r, "judilibre-shadow");
                    t.setDaemon(true);
                    return t;
                }, new ThreadPoolExecutor.AbortPolicy());
        this.flusher = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "judilibre-shadow-flush");
            t.setDaemon(true);
            return t;
        });
        if (jdbc != null) {
            flusher.scheduleWithFixedDelay(this::flushQuietly, 60, 60, TimeUnit.SECONDS);
        }
    }

    /**
     * A live answer to compare, called once it is known (the user's answer does not wait). {@code status} is
     * the live HTTP status, 0 when the call failed (timeout, network, credentials); {@code body} is read on the
     * comparison thread (null when there is none).
     */
    public void submit(String path, Map<String, ?> query, int status, Supplier<JsonNode> body) {
        if (!path.equals("/search") && !path.equals("/decision")) {
            return;   // taxonomy, stats, healthcheck: not compared (completeness has its weekly /stats check)
        }
        String category = category(path, query);
        try {
            pool.execute(() -> {
                try {
                    compare(path, query, status, body, category);
                } catch (RuntimeException e) {
                    log.warn("JUDILIBRE shadow: comparison failed: {}", e.toString());
                    count(category, c -> c.localErrors++);
                }
            });
        } catch (RejectedExecutionException e) {
            count(category, c -> {
                c.requests++;
                c.dropped++;
            });
        }
    }

    static String category(String path, Map<String, ?> query) {
        if (path.equals("/decision")) {
            return "decision";
        }
        try {
            return SearchTranslation.of(LocalJudilibreSource.params(query)).category();
        } catch (SearchTranslation.Rejected e) {
            return "texte";
        }
    }

    void compare(String path, Map<String, ?> query, int status, Supplier<JsonNode> bodySupplier, String category) {
        JsonNode body = status == 200 ? safe(bodySupplier) : null;
        boolean liveFailed = status == 0 || status == 429 || status >= 500 || (status == 200 && body == null);
        if (liveFailed) {
            boolean localOk = localAnswers(path, query);
            count(category, c -> {
                c.requests++;
                c.liveErrors++;
                if (localOk) {
                    c.liveErrorsLocalOk++;
                }
            });
            return;
        }
        if (status != 200) {
            count(category, c -> {
                c.requests++;
                c.liveRejected++;
            });
            return;
        }
        if (freshness.stale()) {
            count(category, c -> {
                c.requests++;
                c.localStale++;
            });
            return;
        }
        if (path.equals("/decision")) {
            compareDecision(query, body, category);
        } else {
            compareSearch(query, body, category);
        }
    }

    private void compareDecision(Map<String, ?> query, JsonNode body, String category) {
        String id = SearchTranslation.first(LocalJudilibreSource.params(query), "id");
        String localDate = local.updateDate(id);
        if (localDate != null) {
            count(category, c -> {
                c.requests++;
                c.compared++;
                c.found++;
            });
            return;
        }
        Instant last = freshness.lastSync();
        String liveDate = body.path("update_date").asString("");
        if (last != null && !liveDate.isEmpty()
                && !LocalDate.parse(liveDate.substring(0, 10)).isBefore(LocalDate.ofInstant(last, ZoneOffset.UTC))) {
            count(category, c -> {
                c.requests++;
                c.pendingSync++;   // updated or published since the last sync: the next one brings it
            });
            return;
        }
        count(category, c -> {
            c.requests++;
            c.compared++;
        });
        miss(category, query, List.of(id), List.of(), 0);
    }

    private void compareSearch(Map<String, ?> query, JsonNode body, String category) {
        List<String> liveIds = new ArrayList<>();
        body.path("results").forEach(r -> liveIds.add(r.path("id").asString("")));
        long liveTotal = body.path("total").asLong(0);
        LocalJudilibreSource.Ids loc;
        try {
            loc = local.searchIds(query);
        } catch (Exception e) {
            count(category, c -> {
                c.requests++;
                c.localErrors++;
            });
            return;
        }
        Set<String> present = local.present(liveIds);
        List<String> comparable = liveIds.stream().filter(present::contains).toList();
        int notSynced = liveIds.size() - comparable.size();
        if (!liveIds.isEmpty() && comparable.isEmpty()) {
            // every live id is missing from the copy: nothing to compare, completeness only
            count(category, c -> {
                c.requests++;
                c.liveIds += liveIds.size();
                c.notSynced += notSynced;
            });
            return;
        }
        double overlap = overlap(comparable, loc.ids());
        boolean firstEqual = comparable.isEmpty() ? loc.ids().isEmpty()
                : !loc.ids().isEmpty() && comparable.getFirst().equals(loc.ids().getFirst());
        boolean totalEqual = Math.abs(liveTotal - loc.total()) <= liveTotal / 1000;
        count(category, c -> {
            c.requests++;
            c.compared++;
            c.liveIds += liveIds.size();
            c.notSynced += notSynced;
            c.overlapSum += overlap;
            if (firstEqual) {
                c.firstEqual++;
            }
            if (totalEqual) {
                c.totalEqual++;
            }
        });
        if (overlap < MISS) {
            miss(category, query, liveIds, loc.ids(), overlap);
        }
    }

    /**
     * Share of the live ids (those the copy holds) the local page also returns; both empty: 1; live empty but
     * local not: 0. (pure function, tested)
     */
    static double overlap(List<String> live, List<String> local) {
        if (live.isEmpty()) {
            return local.isEmpty() ? 1 : 0;
        }
        Set<String> found = new HashSet<>(local);
        return (double) live.stream().filter(found::contains).count() / live.size();
    }

    private boolean localAnswers(String path, Map<String, ?> query) {
        try {
            if (path.equals("/decision")) {
                local.updateDate(SearchTranslation.first(LocalJudilibreSource.params(query), "id"));
            } else {
                local.searchIds(query);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static JsonNode safe(Supplier<JsonNode> body) {
        try {
            JsonNode b = body.get();
            return b != null && b.isObject() ? b : null;
        } catch (RuntimeException e) {
            return null;   // unreadable answer: a live error
        }
    }

    private void count(String category, java.util.function.Consumer<ShadowCounters> change) {
        ShadowCounters.Key key = new ShadowCounters.Key(LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC),
                SearchTranslation.VERSION, category);
        ShadowCounters c = counters.computeIfAbsent(key, k -> new ShadowCounters());
        synchronized (c) {
            change.accept(c);
        }
    }

    private void miss(String category, Map<String, ?> query, List<String> liveIds, List<String> localIds, double overlap) {
        if (misses.size() < MISS_ROWS) {
            misses.add(new Object[] {clock.instant(), category, json.writeValueAsString(LocalJudilibreSource.params(query)),
                    liveIds, localIds, overlap});
        }
    }

    /** The counters not yet written (tests). */
    Map<ShadowCounters.Key, ShadowCounters> snapshot() {
        return counters;
    }

    /** Waits for the queued comparisons (tests). */
    void drain() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while ((pool.getActiveCount() > 0 || !pool.getQueue().isEmpty()) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
    }

    private void flushQuietly() {
        try {
            flush();
        } catch (RuntimeException e) {
            log.warn("JUDILIBRE shadow: aggregates not written ({}), kept for the next minute", e.toString());
        }
    }

    /** Adds the counters to alex_mcp_judilibre.shadow_daily and the misses to alex_mcp_judilibre.shadow_miss. */
    public synchronized void flush() {
        if (jdbc == null) {
            return;
        }
        for (ShadowCounters.Key key : List.copyOf(counters.keySet())) {
            ShadowCounters c = counters.get(key);
            ShadowCounters d;
            synchronized (c) {
                d = c.drain();
            }
            if (d.isEmpty()) {
                continue;
            }
            try {
                ShadowCounters.upsert(jdbc, key, d);
            } catch (RuntimeException e) {
                synchronized (c) {
                    c.add(d);   // not lost: retried next minute
                }
                throw e;
            }
        }
        List<Object[]> rows = new ArrayList<>();
        for (Object[] m; (m = misses.poll()) != null;) {
            rows.add(m);
        }
        if (!rows.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO alex_mcp_judilibre.shadow_miss (at, translation_version, category, params, live_ids, "
                    + "local_ids, overlap) VALUES (?, " + SearchTranslation.VERSION + ", ?, ?::jsonb, ?, ?, ?)", rows, 100,
                    (ps, m) -> {
                        ps.setTimestamp(1, java.sql.Timestamp.from((Instant) m[0]));
                        ps.setString(2, (String) m[1]);
                        ps.setString(3, (String) m[2]);
                        ps.setArray(4, ps.getConnection().createArrayOf("text", ((List<?>) m[3]).toArray()));
                        ps.setArray(5, ps.getConnection().createArrayOf("text", ((List<?>) m[4]).toArray()));
                        ps.setDouble(6, (Double) m[5]);
                    });
            jdbc.update("DELETE FROM alex_mcp_judilibre.shadow_miss WHERE at < now() - interval '30 days' OR at < "
                    + "(SELECT at FROM alex_mcp_judilibre.shadow_miss ORDER BY at DESC OFFSET " + (MISS_ROWS - 1) + " LIMIT 1)");
        }
    }

    /** At shutdown: the comparisons in flight end, the current minute is written. */
    @Override
    public void close() {
        pool.shutdown();
        try {
            pool.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        flusher.shutdownNow();
        flushQuietly();
    }
}
