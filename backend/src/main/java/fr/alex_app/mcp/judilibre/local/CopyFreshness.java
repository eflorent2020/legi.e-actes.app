package fr.alex_app.mcp.judilibre.local;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.jdbc.core.JdbcTemplate;

import fr.alex_app.mcp.judilibre.JudilibreTables;

/**
 * When the copy was last synchronised (last successful delta, else the history date), read from Postgres at
 * most once a minute; stale beyond ALEX_MCP_JUDILIBRE_MAX_STALENESS.
 */
public final class CopyFreshness implements ShadowComparator.Freshness {

    private static final Duration CACHE = Duration.ofMinutes(1);
    private final JdbcTemplate jdbc;
    private final Duration maxStaleness;
    private final Clock clock;
    private volatile Instant cachedAt = Instant.MIN;
    private volatile Instant last;

    public CopyFreshness(JdbcTemplate jdbc, Duration maxStaleness, Clock clock) {
        this.jdbc = jdbc;
        this.maxStaleness = maxStaleness;
        this.clock = clock;
    }

    @Override
    public Instant lastSync() {
        Instant now = clock.instant();
        if (now.isAfter(cachedAt.plus(CACHE))) {
            try {
                java.sql.Timestamp t = jdbc.queryForObject("SELECT COALESCE(last_delta_ok_at, history_date) FROM "
                        + JudilibreTables.SYNC_STATE + " LIMIT 1", java.sql.Timestamp.class);
                last = t == null ? null : t.toInstant();
            } catch (RuntimeException e) {
                last = null;
            }
            cachedAt = now;
        }
        return last;
    }

    @Override
    public boolean stale() {
        Instant l = lastSync();
        return l == null || l.isBefore(clock.instant().minus(maxStaleness));
    }
}
