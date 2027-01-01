package fr.alex_app.mcp.bodacc;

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
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Client de l'API BODACC de la DILA (OpenDataSoft Explore v2.1, jeu {@code annonces-commerciales}) : libre,
 * sans authentification (Licence Ouverte), quota de 7 millions d'appels par jour pour tout le domaine.
 * {@code /records} rend au plus 100 lignes et ne pagine pas au-delà de 10 000 ; {@code /exports/json} rend
 * tout, sans limite — réservé aux requêtes de faible volume.
 *
 * Réponses cachées 10 minutes, au plus 500 (le BODACC paraît une fois par jour ouvré ; OpenDataSoft cache
 * déjà 60 s). Erreurs en français, lisibles par l'assistant ({@link BodaccException}).
 */
@Component
public class BodaccClient {

    static final Duration CACHE_TTL = Duration.ofMinutes(10);
    static final int CACHE_MAX = 500;

    /** Erreur de l'API BODACC rendue à l'assistant (message français). */
    public static class BodaccException extends RuntimeException {

        public BodaccException(String message) {
            super(message);
        }
    }

    private final String base; // sans « / » final
    private final ObjectMapper mapper;
    private final Clock clock;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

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
    public BodaccClient(ObjectMapper mapper, @Value("${alex.alex_mcp.bodacc.url:"
            + "https://bodacc-datadila.opendatasoft.com/api/explore/v2.1/catalog/datasets/annonces-commerciales}")
            String base) {
        this(mapper, base, Clock.systemUTC());
    }

    /** Pour les tests : l'horloge qui fait expirer le cache. */
    BodaccClient(ObjectMapper mapper, String base, Clock clock) {
        this.mapper = mapper;
        this.base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.clock = clock;
    }

    /** GET /records : {@code {"total_count": n, "results": [...]}} (limit ≤ 100, offset + limit ≤ 10 000). */
    public JsonNode records(Map<String, String> query) {
        return get("/records", query);
    }

    /** GET /exports/json : un tableau de toutes les lignes retenues, sans limite de nombre. */
    public JsonNode export(Map<String, String> query) {
        return get("/exports/json", query);
    }

    /**
     * GET /exports/json d'un autre jeu du même catalogue (« glossaire », « ac_mapping_famille_avis »…) : petits
     * jeux de référence, servis par le cache comme le reste.
     */
    public JsonNode exportDataset(String dataset, Map<String, String> query) {
        if (!dataset.matches("[a-z0-9_-]+")) {
            throw new IllegalArgumentException("jeu de données invalide : " + dataset);
        }
        return getUrl(url(base.substring(0, base.lastIndexOf('/') + 1) + dataset, "/exports/json", query));
    }

    private JsonNode get(String path, Map<String, String> query) {
        return getUrl(url(base, path, query));
    }

    private JsonNode getUrl(String url) {
        Cached hit = cache.get(url);
        if (hit != null && clock.instant().isBefore(hit.expiry())) {
            return hit.value();
        }
        JsonNode value = fetch(url);
        cache.put(url, new Cached(value, clock.instant().plus(CACHE_TTL)));
        return value;
    }

    private JsonNode fetch(String url) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<byte[]> res;
        try {
            res = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new BodaccException("BODACC : l'API de la DILA n'a pas répondu (" + e.getMessage()
                    + "), réessayer plus tard.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BodaccException("BODACC : appel interrompu.");
        }
        String body = new String(res.body(), StandardCharsets.UTF_8);
        if (res.statusCode() >= 300) {
            throw new BodaccException(errorMessage(res.statusCode(), body));
        }
        try {
            return mapper.readTree(body);
        } catch (RuntimeException e) {
            throw new BodaccException("BODACC : réponse inattendue (non JSON).");
        }
    }

    /** Message d'erreur pour une réponse en échec ; le message OpenDataSoft est repris s'il existe. (pure, testée) */
    String errorMessage(int status, String body) {
        String detail = odsMessage(body);
        if (status == 400) {
            return "BODACC : requête refusée (400)" + (detail.isEmpty() ? "." : " : " + detail);
        }
        if (status == 404) {
            return "BODACC : jeu de données introuvable (404) : l'API de la DILA a peut-être changé d'adresse.";
        }
        if (status == 429) {
            return "BODACC : quota de l'API de la DILA dépassé (429) : ne pas réessayer avant demain.";
        }
        return status >= 500 ? "BODACC : service de la DILA indisponible (" + status + "), réessayer plus tard."
                : "BODACC : erreur HTTP " + status + (detail.isEmpty() ? "." : " : " + detail);
    }

    private String odsMessage(String body) {
        try {
            String m = mapper.readTree(body).path("message").asString("");
            return m.length() > 300 ? m.substring(0, 300) + "…" : m;
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** URL avec sa query (valeurs vides omises, encodage UTF-8). (pure, testée) */
    static String url(String base, String path, Map<String, String> query) {
        StringBuilder qs = new StringBuilder();
        query.forEach((k, v) -> {
            if (v != null && !v.isEmpty()) {
                qs.append(qs.isEmpty() ? '?' : '&')
                        .append(URLEncoder.encode(k, StandardCharsets.UTF_8))
                        .append('=')
                        .append(URLEncoder.encode(v, StandardCharsets.UTF_8));
            }
        });
        return base + path + qs;
    }
}
