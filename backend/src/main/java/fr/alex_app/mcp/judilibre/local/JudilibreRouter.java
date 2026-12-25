package fr.alex_app.mcp.judilibre.local;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fr.alex_app.mcp.judilibre.JudilibreSource;
import fr.alex_app.mcp.mcp.JudilibreUpstream;
import tools.jackson.databind.JsonNode;

/**
 * The JUDILIBRE source of the MCP tools, by mode (docs/JUDILIBRE-importer.md §11): live → the API; shadow → the
 * API, then a background comparison with the copy; local → the copy, or the API when the copy is stale, does
 * not serve the path, fails, or lacks the decision (published since the last sync).
 */
public final class JudilibreRouter implements JudilibreSource {

    private static final Logger log = LoggerFactory.getLogger(JudilibreRouter.class);

    private final JudilibreBackend backend;
    private final JudilibreUpstream live;
    private final LocalJudilibreSource local;
    private final ShadowComparator shadow;
    private final ShadowComparator.Freshness freshness;
    private final ThreadLocal<String> source = new ThreadLocal<>();

    public JudilibreRouter(JudilibreBackend backend, JudilibreUpstream live, LocalJudilibreSource local,
            ShadowComparator shadow, ShadowComparator.Freshness freshness) {
        this.backend = backend;
        this.live = live;
        this.local = local;
        this.shadow = shadow;
        this.freshness = freshness;
    }

    public JudilibreBackend backend() {
        return backend;
    }

    @Override
    public JsonNode get(String path, Map<String, ?> query) {
        return switch (backend) {
            case LIVE -> live(path, query);
            case SHADOW -> shadowed(path, query);
            case LOCAL -> localFirst(path, query);
        };
    }

    /** « Source : … » of the last answer on this thread (the line the MCP tools add). */
    @Override
    public String lastSource() {
        return source.get();
    }

    private JsonNode live(String path, Map<String, ?> query) {
        source.set("JUDILIBRE en direct");
        return live.get(path, query);
    }

    private JsonNode shadowed(String path, Map<String, ?> query) {
        JsonNode v;
        try {
            v = live(path, query);
        } catch (JudilibreUpstream.UpstreamException e) {
            shadow.submit(path, query, e.status(), () -> null);
            throw e;
        }
        shadow.submit(path, query, 200, () -> v);
        return v;
    }

    private JsonNode localFirst(String path, Map<String, ?> query) {
        if (!LocalJudilibreSource.PATHS.contains(path) || freshness.stale()) {
            return live(path, query);
        }
        try {
            JsonNode v = local.get(path, query);
            Instant last = freshness.lastSync();
            source.set("copie locale du " + (last == null ? "?" : last.atOffset(ZoneOffset.UTC).toLocalDate()));
            return v;
        } catch (LocalJudilibreSource.LocalError e) {
            if (e.status() == 404 && path.equals("/decision")) {
                return live(path, query);   // published since the last sync
            }
            throw new JudilibreUpstream.UpstreamException(JudilibreUpstream.errorMessage(e.status(), null, e.getMessage()),
                    e.status());
        } catch (RuntimeException e) {
            log.warn("JUDILIBRE local {} failed, live fallback: {}", path, e.toString());
            return live(path, query);
        }
    }
}
