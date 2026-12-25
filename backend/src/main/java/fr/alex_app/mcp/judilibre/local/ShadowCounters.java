package fr.alex_app.mcp.judilibre.local;

import java.time.LocalDate;

import org.springframework.jdbc.core.JdbcTemplate;

/** One row of alex_mcp_judilibre.shadow_daily being counted in memory (guarded by its own monitor). */
final class ShadowCounters {

    record Key(LocalDate day, int version, String category) {
    }

    long requests;
    long compared;
    long dropped;
    long liveErrors;
    long liveErrorsLocalOk;
    long liveRejected;
    long localStale;
    long pendingSync;
    long liveIds;
    long notSynced;
    long localErrors;
    double overlapSum;
    long firstEqual;
    long totalEqual;
    long found;

    /** The counts so far, and zero here. */
    ShadowCounters drain() {
        ShadowCounters d = new ShadowCounters();
        d.add(this);
        requests = compared = dropped = liveErrors = liveErrorsLocalOk = liveRejected = localStale = pendingSync = 0;
        liveIds = notSynced = localErrors = firstEqual = totalEqual = found = 0;
        overlapSum = 0;
        return d;
    }

    void add(ShadowCounters o) {
        requests += o.requests;
        compared += o.compared;
        dropped += o.dropped;
        liveErrors += o.liveErrors;
        liveErrorsLocalOk += o.liveErrorsLocalOk;
        liveRejected += o.liveRejected;
        localStale += o.localStale;
        pendingSync += o.pendingSync;
        liveIds += o.liveIds;
        notSynced += o.notSynced;
        localErrors += o.localErrors;
        overlapSum += o.overlapSum;
        firstEqual += o.firstEqual;
        totalEqual += o.totalEqual;
        found += o.found;
    }

    boolean isEmpty() {
        return requests == 0 && localErrors == 0;
    }

    /** Adds these counts to the day's row. */
    static void upsert(JdbcTemplate jdbc, Key k, ShadowCounters d) {
        jdbc.update("""
                INSERT INTO alex_mcp_judilibre.shadow_daily (day, translation_version, category, requests, compared, dropped,
                    live_errors, live_errors_local_ok, live_rejected, local_stale, pending_sync, live_ids, not_synced,
                    local_errors, overlap_sum, first_equal, total_equal, found)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (day, translation_version, category) DO UPDATE SET
                    requests = shadow_daily.requests + EXCLUDED.requests,
                    compared = shadow_daily.compared + EXCLUDED.compared,
                    dropped = shadow_daily.dropped + EXCLUDED.dropped,
                    live_errors = shadow_daily.live_errors + EXCLUDED.live_errors,
                    live_errors_local_ok = shadow_daily.live_errors_local_ok + EXCLUDED.live_errors_local_ok,
                    live_rejected = shadow_daily.live_rejected + EXCLUDED.live_rejected,
                    local_stale = shadow_daily.local_stale + EXCLUDED.local_stale,
                    pending_sync = shadow_daily.pending_sync + EXCLUDED.pending_sync,
                    live_ids = shadow_daily.live_ids + EXCLUDED.live_ids,
                    not_synced = shadow_daily.not_synced + EXCLUDED.not_synced,
                    local_errors = shadow_daily.local_errors + EXCLUDED.local_errors,
                    overlap_sum = shadow_daily.overlap_sum + EXCLUDED.overlap_sum,
                    first_equal = shadow_daily.first_equal + EXCLUDED.first_equal,
                    total_equal = shadow_daily.total_equal + EXCLUDED.total_equal,
                    found = shadow_daily.found + EXCLUDED.found""",
                k.day(), k.version(), k.category(), d.requests, d.compared, d.dropped, d.liveErrors, d.liveErrorsLocalOk,
                d.liveRejected, d.localStale, d.pendingSync, d.liveIds, d.notSynced, d.localErrors, d.overlapSum,
                d.firstEqual, d.totalEqual, d.found);
    }
}
