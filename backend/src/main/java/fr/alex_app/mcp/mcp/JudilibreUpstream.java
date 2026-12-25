package fr.alex_app.mcp.mcp;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import fr.alex_app.mcp.piste.PisteAuth;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Appels sortants du serveur MCP vers l'API JUDILIBRE en production sur PISTE : mêmes URL et jeton OAuth
 * que le proxy web ({@link PisteAuth}, propriétés alex.alex_mcp.judilibre.*), mais en interne au processus — le
 * serveur MCP ne se rappelle pas lui-même. Les réponses (des GET, seules opérations du contrat) sont
 * cachées 1 jour, au plus 5000 : chaque réponse servie par le cache évite un appel au quota PISTE de
 * l'application, partagé avec les clients de l'API.
 *
 * Erreurs en français, lisibles par l'assistant : 429 avec délai lisible, 502 amont injoignable ou
 * identifiants absents. Une 401 de l'amont invalide le jeton et n'entraîne qu'un seul renouvellement.
 */
@Component
public class JudilibreUpstream implements fr.alex_app.mcp.judilibre.JudilibreSource {

    /**
     * Durée de vie du cache : 1 jour. Une décision publiée peut encore changer — JUDILIBRE publie environ
     * 2 400 opérations par jour, dont des mises à jour (ré-pseudonymisation) et des suppressions (erreur
     * d'occultation) : au-delà d'un jour, le cache servirait une décision retirée ou périmée.
     */
    static final Duration CACHE_TTL = Duration.ofDays(1);
    static final int CACHE_MAX = 5000;

    /** Erreur amont rendue à l'assistant (message français, sans secret). */
    public static class UpstreamException extends RuntimeException {

        private final int status;

        public UpstreamException(String message) {
            this(message, 0);
        }

        /** @param status the upstream HTTP status, 0 when there was none (network, credentials) */
        public UpstreamException(String message, int status) {
            super(message);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    private final String base; // sans « / » final
    private final PisteAuth auth;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Clock clock;

    /** Cache LRU (la lecture rafraîchit l'entrée) borné à {@link #CACHE_MAX} entrées, TTL à la lecture. */
    private final Map<String, Cached> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
                    return size() > CACHE_MAX;
                }
            });

    private record Cached(JsonNode value, Instant expiry) {
    }

    @Autowired
    public JudilibreUpstream(ObjectMapper mapper,
            @Value("${alex.alex_mcp.judilibre.url:https://api.piste.gouv.fr/cassation/judilibre/v1.0}") String upstream,
            @Value("${alex.alex_mcp.piste.oauth-url:https://oauth.piste.gouv.fr/api/oauth/token}") String oauthUrl,
            @Value("${alex.alex_mcp.judilibre.client-id:}") String clientId,
            @Value("${alex.alex_mcp.judilibre.client-secret:}") String clientSecret) {
        this(mapper, upstream, oauthUrl, clientId, clientSecret, Clock.systemUTC());
    }

    /** Pour les tests : l'horloge qui fait expirer le cache. */
    JudilibreUpstream(ObjectMapper mapper, String upstream, String oauthUrl, String clientId, String clientSecret,
            Clock clock) {
        this.clock = clock;
        this.mapper = mapper;
        this.base = upstream.endsWith("/") ? upstream.substring(0, upstream.length() - 1) : upstream;
        this.auth = new PisteAuth(oauthUrl, clientId, clientSecret, http, mapper);
    }

    /**
     * GET {@code path} (commence par « / ») avec {@code query} (valeurs : String, Number, Boolean ou
     * List — tableaux répétés, valeurs vides omises). La réponse JSON, du cache quand elle y est.
     */
    @Override
    public JsonNode get(String path, Map<String, ?> query) {
        String url = buildUrl(base, path, query);
        Cached hit = cache.get(url);
        if (hit != null && clock.instant().isBefore(hit.expiry())) {
            return hit.value();
        }
        JsonNode value = fetch(url);
        cache.put(url, new Cached(value, clock.instant().plus(CACHE_TTL)));
        return value;
    }

    private JsonNode fetch(String url) {
        HttpResponse<byte[]> res = send(url, token());
        if (res.statusCode() == 401) { // jeton expiré ou révoqué côté serveur : un seul renouvellement
            auth.invalidate();
            res = send(url, token());
        }
        String body = new String(res.body(), StandardCharsets.UTF_8);
        if (res.statusCode() >= 300) {
            throw new UpstreamException(errorMessage(res.statusCode(),
                    res.headers().firstValue("retry-after").orElse(null), body), res.statusCode());
        }
        try {
            return mapper.readTree(body);
        } catch (RuntimeException e) {
            throw new UpstreamException("Judilibre : réponse inattendue (non JSON) : " + trim(body));
        }
    }

    private String token() {
        try {
            return auth.token();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UpstreamException("Judilibre : appel interrompu.");
        } catch (IOException e) {
            throw new UpstreamException(credsMissing(e)
                    ? "Judilibre : les identifiants PISTE de ce serveur sont absents (ALEX_MCP_JUDILIBRE_CLIENT_ID/SECRET) : l'API JUDILIBRE n'est pas accessible pour l'instant — ne pas réessayer."
                    : "Judilibre : impossible d'obtenir le jeton PISTE (" + e.getMessage() + ").");
        }
    }

    private HttpResponse<byte[]> send(String url, String token) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new UpstreamException("Judilibre : l'API en amont n'a pas répondu (" + e.getMessage() + ").");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UpstreamException("Judilibre : appel interrompu.");
        }
    }

    /** Message d'erreur pour une réponse amont en échec. (fonction pure, testée) */
    public static String errorMessage(int status, String retryAfter, String body) {
        String detail = body == null || body.isBlank() ? "" : " Réponse : " + trim(body.strip());
        return switch (status) {
            case 400 -> "Judilibre : requête refusée (400), paramètres invalides." + detail;
            case 401 -> "Judilibre : identifiants PISTE refusés (401) : vérifier les identifiants du serveur.";
            case 403 -> "Judilibre : accès refusé (403) : l'application PISTE de ce serveur n'est pas abonée à l'API JUDILIBRE.";
            case 404 -> "Judilibre : document introuvable (404)." + detail;
            case 429 -> "Judilibre : quota de l'API JUDILIBRE dépassé (429)." + retryAfterText(retryAfter) + " Ne pas réessayer avant.";
            default -> status >= 500
                    ? "Judilibre : service indisponible (" + status + "), réessayer plus tard."
                    : "Judilibre : erreur HTTP " + status + "." + detail;
        };
    }

    /** « Nouvel essai possible dans … » d'après l'en-tête Retry-After (en secondes), sinon rien. */
    private static String retryAfterText(String retryAfter) {
        String v = retryAfter == null ? "" : retryAfter.trim();
        return v.matches("\\d+") ? " Nouvel essai possible dans " + Texts.humanDelay(Long.parseLong(v)) + "." : "";
    }

    /** URL amont avec sa query : tableaux répétés, valeurs vides omises, espaces en « + ». (fonction pure, testée) */
    static String buildUrl(String base, String path, Map<String, ?> query) {
        StringBuilder qs = new StringBuilder();
        for (Map.Entry<String, ?> e : query.entrySet()) {
            Object v = e.getValue();
            for (Object x : v instanceof List<?> list ? list : List.of((Object) (v == null ? "" : v))) {
                if (x == null || String.valueOf(x).isEmpty()) {
                    continue;
                }
                qs.append(qs.isEmpty() ? '?' : '&')
                        .append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8))
                        .append('=')
                        .append(URLEncoder.encode(String.valueOf(x), StandardCharsets.UTF_8));
            }
        }
        return base + path + qs;
    }

    private static boolean credsMissing(IOException e) {
        return e.getMessage() != null && e.getMessage().toLowerCase(Locale.ROOT).contains("no piste credentials");
    }

    private static String trim(String s) {
        return s.length() > 200 ? s.substring(0, 200) + "…" : s;
    }
}
