package fr.alex_app.mcp.piste;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * PISTE's OAuth (oauth.piste.gouv.fr, grant client_credentials): fetches the Bearer token of a PISTE app and
 * caches it until shortly before its announced expiry. Generic across PISTE's APIs (JUDILIBRE, Légifrance, …):
 * one instance per app (client id + secret), the same flow as tools/piste/record.py.
 */
public class PisteAuth {

    private static final Logger log = LoggerFactory.getLogger(PisteAuth.class);

    /** Refreshed before the announced expiry: clock skew and in-flight requests must not use a dead token. */
    private static final Duration MARGIN = Duration.ofSeconds(60);

    private final URI oauthUrl;
    private final String clientId;
    private final String clientSecret;
    private final HttpClient http;
    private final ObjectMapper mapper;

    private volatile Cached cached;

    private record Cached(String token, Instant expiry) {
    }

    public PisteAuth(String oauthUrl, String clientId, String clientSecret, HttpClient http, ObjectMapper mapper) {
        this.oauthUrl = URI.create(oauthUrl);
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.http = http;
        this.mapper = mapper;
    }

    /** The token value (without the "Bearer " prefix), from the cache while it stays valid. */
    public String token() throws IOException, InterruptedException {
        Cached c = cached;
        if (fresh(c)) {
            return c.token();
        }
        synchronized (this) {
            c = cached;
            if (!fresh(c)) {
                cached = c = fetch();
            }
            return c.token();
        }
    }

    /** Forgets the cached token; the next {@link #token()} fetches a fresh one (the upstream answered 401). */
    public void invalidate() {
        cached = null;
    }

    private static boolean fresh(Cached c) {
        return c != null && Instant.now().isBefore(c.expiry());
    }

    private Cached fetch() throws IOException, InterruptedException {
        if (clientId.isBlank() || clientSecret.isBlank()) {
            throw new IOException("no PISTE credentials configured (client id / client secret are empty)");
        }
        String form = "grant_type=client_credentials"
                + "&client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                + "&client_secret=" + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8)
                + "&scope=openid";
        HttpRequest request = HttpRequest.newBuilder(oauthUrl)
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> res = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            throw new IOException("PISTE token request -> HTTP " + res.statusCode());
        }
        JsonNode doc = mapper.readTree(res.body());
        String token = doc.path("access_token").asString("");
        if (token.isEmpty()) {
            throw new IOException("PISTE token response without access_token");
        }
        long expiresIn = doc.path("expires_in").asLong(3600);
        log.info("PISTE token fetched (expires in {} s)", expiresIn);
        return new Cached(token, Instant.now().plusSeconds(expiresIn).minus(MARGIN));
    }
}
