package fr.alex_app.mcp.stats;

import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /stats} (docs/STATS.md) : les statistiques plateforme, publiques, cache HTTP 24 h, ETag/304.
 * Hors contrat (comme {@code /judilibre-copie/status}) : {@code /judilibre/stats} reste le contrat JUDILIBRE.
 * Aucun appel PISTE ; ne lit que Postgres. Pas dans {@code alex.alex_mcp.auth.protect} : route publique.
 */
@RestController
@Profile("!importer")
public class StatsController {

    private final StatsService service;
    private final Duration maxAge;

    StatsController(StatsService service, @Value("${alex.alex_mcp.stats.max-age:24h}") Duration maxAge) {
        this.service = service;
        this.maxAge = maxAge;
    }

    @GetMapping("/stats")
    ResponseEntity<Map<String, Object>> stats(
            @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) {
        StatsService.Result r = service.current();
        CacheControl cache = CacheControl.maxAge(maxAge).cachePublic();
        if (etagMatches(r.etag(), ifNoneMatch)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).cacheControl(cache).eTag(r.etag()).build();
        }
        ResponseEntity.BodyBuilder ok = ResponseEntity.ok().cacheControl(cache).eTag(r.etag());
        if (r.lastModified() != null) {
            ok.lastModified(r.lastModified());
        }
        return ok.body(r.body());
    }

    /** {@code If-None-Match} : liste de validators, joker {@code *}, validators faibles {@code W/} tolérés. */
    static boolean etagMatches(String etag, String header) {
        if (header == null || header.isBlank()) {
            return false;
        }
        for (String part : header.split(",")) {
            String t = part.strip();
            if (t.equals("*")) {
                return true;
            }
            if (t.startsWith("W/")) {
                t = t.substring(2);
            }
            if (t.equals(etag)) {
                return true;
            }
        }
        return false;
    }
}
