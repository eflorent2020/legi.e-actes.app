package fr.alex_app.mcp.judilibre;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.DoubleSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fr.alex_app.mcp.piste.PisteAuth;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/**
 * Le client PISTE de l'importeur JUDILIBRE (docs/JUDILIBRE-importer.md §4, règles 6 à 9) : chaque appel passe
 * par le {@link JudilibreRateLimiter} et est compté ; les refus de quota deviennent des pauses, les pannes
 * passagères des reprises espacées, puis une {@link UnavailableException}.
 */
public class JudilibreClient {

    private static final Logger log = LoggerFactory.getLogger(JudilibreClient.class);

    /** Un Retry-After au-delà : pause plutôt qu'attente. */
    static final Duration MAX_WAIT = Duration.ofSeconds(120);
    /** Refus de quota sans Retry-After : trois essais espacés, puis pause d'une heure. */
    static final List<Duration> QUOTA_RETRIES = List.of(Duration.ofSeconds(5), Duration.ofSeconds(30),
            Duration.ofSeconds(120));
    static final Duration QUOTA_PAUSE = Duration.ofHours(1);
    /**
     * Pannes passagères (502, 504, 503 hors quota, 400 de la passerelle PISTE, réseau) : reprises 1, 2, 4… 60 s,
     * huit au plus.
     */
    static final int TRANSIENT_ATTEMPTS = 8;
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(120);

    /** Enregistre chaque appel (alex_mcp_judilibre.quota_usage). */
    public interface UsageSink {
        void record(Scope scope, long bytes, String rateLimitHeader);
    }

    /** Un lot de /scan : les décisions, le curseur du lot suivant (query string), le total annoncé. */
    public record ScanBatch(List<JsonNode> results, String nextBatch, Integer total, Instant fetchedAt, long bytes) {
    }

    /** JUDILIBRE n'a pas répondu après toutes les reprises : la tranche ou la commande échoue. */
    public static class UnavailableException extends RuntimeException {
        public UnavailableException(String message) {
            super(message);
        }
    }

    private final String base;
    private final PisteAuth auth;
    private final HttpClient http;
    private final ObjectMapper mapper;
    /** Lecture d'un élément au milieu d'un flux : la suite du document n'est pas une erreur. */
    private final ObjectReader element;
    private final JudilibreRateLimiter limiter;
    private final UsageSink sink;
    private final Clock clock;
    private final JudilibreRateLimiter.Sleeper sleeper;
    private final DoubleSupplier jitter;

    public JudilibreClient(String baseUrl, PisteAuth auth, HttpClient http, ObjectMapper mapper,
            JudilibreRateLimiter limiter, UsageSink sink, Clock clock, JudilibreRateLimiter.Sleeper sleeper,
            DoubleSupplier jitter) {
        this.base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.auth = auth;
        this.http = http;
        this.mapper = mapper;
        this.element = mapper.readerFor(JsonNode.class).without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.limiter = limiter;
        this.sink = sink;
        this.clock = clock;
        this.sleeper = sleeper;
        this.jitter = jitter;
    }

    /** GET {@code pathAndQuery} (ex. {@code /stats?jurisdiction=cc&keys=year}) ; vide sur 404. */
    public Optional<JsonNode> get(Scope scope, String pathAndQuery) throws InterruptedException {
        byte[] body = call(scope, pathAndQuery);
        return body == null ? Optional.empty() : Optional.of(mapper.readTree(body));
    }

    /**
     * Un lot de /scan. {@code query} est la query string sans « ? » : celle du premier lot, ou {@code next_batch}
     * du lot précédent, réutilisé tel quel. Lecture en flux : seules les décisions sont gardées en arbres.
     */
    public ScanBatch scan(Scope scope, String query) throws InterruptedException {
        byte[] body = call(scope, "/scan?" + query);
        Instant fetchedAt = clock.instant();
        if (body == null) {
            throw new IllegalStateException("/scan a répondu 404");
        }
        List<JsonNode> results = new ArrayList<>();
        String next = null;
        Integer total = null;
        try (JsonParser p = mapper.createParser(body)) {
            if (p.nextToken() != JsonToken.START_OBJECT) {
                throw new IllegalStateException("/scan : réponse illisible");
            }
            while (p.nextToken() == JsonToken.PROPERTY_NAME) {
                String name = p.currentName();
                JsonToken t = p.nextToken();
                switch (name) {
                    case "results" -> {
                        if (t == JsonToken.START_ARRAY) {
                            while (p.nextToken() == JsonToken.START_OBJECT) {
                                results.add(element.readValue(p));
                            }
                        }
                    }
                    case "next_batch" -> next = t == JsonToken.VALUE_STRING ? p.getString() : null;
                    case "total" -> total = t == JsonToken.VALUE_NUMBER_INT ? p.getIntValue() : null;
                    default -> p.skipChildren();
                }
            }
        }
        return new ScanBatch(results, next == null || next.isBlank() ? null : next, total, fetchedAt, body.length);
    }

    /** L'appel avec sa politique de reprise : le corps (200), null (404), ou une exception. */
    private byte[] call(Scope scope, String pathAndQuery) throws InterruptedException {
        URI uri = URI.create(base + pathAndQuery);
        int quotaRetries = 0;
        int transientAttempts = 0;
        boolean renewed = false;
        while (true) {
            limiter.beforeCall(scope);
            HttpResponse<byte[]> res;
            try {
                res = send(uri);
            } catch (IOException e) {
                transientAttempts = transientFailure(scope, uri, transientAttempts, e.toString());
                continue;
            }
            String rateLimit = res.headers().firstValue("x-rate-limit").orElse(null);
            limiter.afterCall(scope, res.body().length, JudilibreRateLimiter.parse(rateLimit, mapper));
            sink.record(scope, res.body().length, rateLimit);
            int status = res.statusCode();
            String text = status == 200 ? "" : new String(res.body(), StandardCharsets.UTF_8);
            if (status == 200) {
                return res.body();
            }
            if (status == 404) {
                return null;
            }
            if (status == 401 && !renewed) {
                auth.invalidate();
                renewed = true;
                continue;
            }
            if (status == 429 || ((status == 403 || status == 503) && mentionsQuota(text))) {
                Optional<Duration> retryAfter = retryAfter(res.headers().firstValue("Retry-After").orElse(null));
                quotaRetries = quotaRefusal(scope, uri, status, retryAfter, quotaRetries);
                continue;
            }
            if (status == 502 || status == 503 || status == 504 || (status == 400 && gatewayGlitch(text))) {
                transientAttempts = transientFailure(scope, uri, transientAttempts, "HTTP " + status);
                continue;
            }
            throw new IllegalStateException("JUDILIBRE " + uri.getPath() + " -> HTTP " + status + " : "
                    + text.substring(0, Math.min(text.length(), 300)));
        }
    }

    private HttpResponse<byte[]> send(URI uri) throws IOException, InterruptedException {
        String token;
        try {
            token = auth.token();
        } catch (IOException e) {
            throw new IOException("jeton PISTE : " + e.getMessage(), e);
        }
        HttpRequest req = HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + token).header("Accept", "application/json").GET().build();
        return http.send(req, HttpResponse.BodyHandlers.ofByteArray());
    }

    /** Refus de quota : attente courte, ou trois essais espacés, ou pause (commune à l'application). */
    private int quotaRefusal(Scope scope, URI uri, int status, Optional<Duration> retryAfter, int retries)
            throws InterruptedException {
        if (retryAfter.isPresent()) {
            Duration ra = retryAfter.get();
            if (ra.compareTo(MAX_WAIT) > 0 || retries >= QUOTA_RETRIES.size()) {
                throw new QuotaPauseException(scope, clock.instant().plus(ra), "http_" + status, true);
            }
            log.warn("JUDILIBRE {} : quota ({}), nouvel essai dans {} s", uri.getPath(), status, ra.toSeconds());
            sleeper.sleep(ra);
            return retries + 1;
        }
        if (retries >= QUOTA_RETRIES.size()) {
            throw new QuotaPauseException(scope, clock.instant().plus(QUOTA_PAUSE), "http_" + status, true);
        }
        Duration d = QUOTA_RETRIES.get(retries);
        log.warn("JUDILIBRE {} : quota ({}) sans Retry-After, nouvel essai dans {} s", uri.getPath(), status,
                d.toSeconds());
        sleeper.sleep(d);
        return retries + 1;
    }

    private int transientFailure(Scope scope, URI uri, int attempts, String why) throws InterruptedException {
        int n = attempts + 1;
        if (n >= TRANSIENT_ATTEMPTS) {
            throw new UnavailableException("JUDILIBRE " + uri.getPath() + " indisponible après " + n
                    + " essais (" + why + ")");
        }
        long base = Math.min(60, 1L << (n - 1));
        Duration d = Duration.ofMillis((long) (base * 1000 * (0.5 + jitter.getAsDouble())));
        log.warn("JUDILIBRE {} : {} ({}), essai {}/{} dans {} ms", uri.getPath(), why, scope.db(), n,
                TRANSIENT_ATTEMPTS, d.toMillis());
        sleeper.sleep(d);
        return n;
    }

    /**
     * Un 400 de la passerelle PISTE, pas de JUDILIBRE : {@code {"ErrorDescription" : "Environnement non configuré",
     * "ErrorCode" : "400"}}, vu au milieu d'un delta (25/12/2026) alors que le même appel passait avant et après.
     * Les vrais 400 de JUDILIBRE ont la forme {@code {"route":…,"errors":[…]}} et remontent.
     */
    static boolean gatewayGlitch(String body) {
        return body.contains("ErrorDescription") && body.toLowerCase(Locale.ROOT).contains("environnement non configur");
    }

    static boolean mentionsQuota(String body) {
        String b = body.toLowerCase(Locale.ROOT);
        return b.contains("quota") || b.contains("throttl") || b.contains("rate");
    }

    /** Retry-After : un nombre de secondes, ou une date HTTP ; illisible : absent. */
    Optional<Duration> retryAfter(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String v = value.strip();
        try {
            return Optional.of(Duration.ofSeconds(Math.max(0, Long.parseLong(v))));
        } catch (NumberFormatException e) {
            try {
                Instant at = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                Duration d = Duration.between(clock.instant(), at);
                return Optional.of(d.isNegative() ? Duration.ZERO : d);
            } catch (DateTimeParseException e2) {
                return Optional.empty();
            }
        }
    }
}
