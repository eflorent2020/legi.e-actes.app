package fr.alex_app.mcp.auth;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;

/**
 * Les clés publiques qui signent les jetons d'accès e-actes, lues dans le JWKS de l'émetteur
 * ({@code /.well-known/jwks.json}) et gardées en mémoire. Rythme fixé par la design (§2.3) : jeu de clés
 * rafraîchi au plus toutes les {@link #CACHE} (10 min), et relecture immédiate quand un {@code kid} est inconnu —
 * une par {@link #RELOAD} seulement (les clés tournent chaque jour et changent à chaque redémarrage de l'API,
 * pas à chaque requête).
 *
 * Seules les clés publiques P-256 (ES256) du jeu sont retenues ; une partie privée publiée par erreur ne serait
 * jamais utilisée pour vérifier une signature. Une erreur réseau ou une réponse invalide conserve le dernier jeu :
 * le service continue d'accueillir les jetons déjà signés, et refuse les autres — jamais il n'ouvre l'accès.
 *
 * Une requête ne bloque jamais les autres : une clé connue est servie tout de suite, même périmée, le jeu étant
 * relu en arrière-plan ; seul un {@code kid} inconnu attend la relecture. Une seule relecture à la fois — les
 * appels concurrents attendent la même.
 */
final class JwkKeys {

    static final Duration CACHE = Duration.ofMinutes(10);
    static final Duration RELOAD = Duration.ofMinutes(1);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int MAX_BODY = 64 * 1024;

    private static final Logger log = LoggerFactory.getLogger(JwkKeys.class);

    private final URI url;
    private final HttpClient http;
    private final Clock clock;

    private final Executor background;

    private volatile Map<String, ECKey> keys = Map.of();
    private volatile Instant fetchedAt = Instant.EPOCH;
    /** Gardés par {@code this} : la dernière tentative (rythme) et la relecture en cours (une seule à la fois). */
    private Instant lastAttempt = Instant.EPOCH;
    private CompletableFuture<Void> inFlight;

    JwkKeys(URI url, HttpClient http, Clock clock) {
        this(url, http, clock, task -> Thread.ofVirtual().name("jwks-refresh").start(task));
    }

    /** @param background où relire un jeu périmé sans faire attendre la requête (les tests : sur place) */
    JwkKeys(URI url, HttpClient http, Clock clock, Executor background) {
        this.url = url;
        this.http = http;
        this.clock = clock;
        this.background = background;
    }

    /** La clé publique qui va avec ce {@code kid}, {@code null} si l'émetteur ne la publie pas (ou ne répond pas). */
    ECKey get(String kid) {
        Instant now = clock.instant();
        ECKey known = keys.get(kid);
        if (known != null) {
            if (now.isAfter(fetchedAt.plus(CACHE))) {
                refreshInBackground(now);
                return keys.get(kid); // la relecture a pu aboutir entre-temps : son jeu fait foi
            }
            return known;
        }
        Refresh refresh = claim(now);
        if (refresh == null) {
            return null; // relu il y a moins d'une minute : kid inconnu, refus
        }
        if (refresh.mine()) {
            run(refresh.done());
        } else {
            refresh.done().join(); // borné par les délais du client HTTP
        }
        return keys.get(kid);
    }

    /** Une relecture : celle qu'on vient de réserver ({@code mine}), ou celle déjà en cours qu'on attend. */
    private record Refresh(CompletableFuture<Void> done, boolean mine) {
    }

    /** {@code null} quand une relecture a déjà été tentée il y a moins d'une {@link #RELOAD}. */
    private synchronized Refresh claim(Instant now) {
        if (inFlight != null && !inFlight.isDone()) {
            return new Refresh(inFlight, false);
        }
        if (now.isBefore(lastAttempt.plus(RELOAD))) {
            return null;
        }
        lastAttempt = now;
        inFlight = new CompletableFuture<>();
        return new Refresh(inFlight, true);
    }

    private void refreshInBackground(Instant now) {
        Refresh refresh = claim(now);
        if (refresh == null || !refresh.mine()) {
            return;
        }
        try {
            background.execute(() -> run(refresh.done()));
        } catch (RejectedExecutionException e) {
            refresh.done().complete(null);
        }
    }

    private void run(CompletableFuture<Void> done) {
        try {
            fetch(clock.instant());
        } finally {
            done.complete(null);
        }
    }

    /** Remplace le jeu quand le JWKS répond un jeu de clés analysable ; sinon garde le précédent. */
    private void fetch(Instant now) {
        try {
            HttpRequest request = HttpRequest.newBuilder(url).timeout(TIMEOUT).GET().build();
            HttpResponse<String> res = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) {
                log.warn("jwks: {} -> HTTP {}", url, res.statusCode());
                return;
            }
            String body = res.body();
            if (body.length() > MAX_BODY) {
                log.warn("jwks: {} -> réponse trop volumineuse ({} octets)", url, body.length());
                return;
            }
            Map<String, ECKey> parsed = parse(body);
            this.keys = parsed;
            this.fetchedAt = now;
            log.info("jwks: {} clés publiques de l'émetteur chargées", parsed.size());
        } catch (Exception e) {
            log.warn("jwks: {} -> {}", url, e.toString());
        }
    }

    /** Par {@code kid} : les ECKey publiques P-256 du jeu, les autres (RSA, courbes autres, secret) sont ignorées. */
    private static Map<String, ECKey> parse(String body) throws Exception {
        Map<String, ECKey> byKid = new HashMap<>();
        for (JWK jwk : JWKSet.parse(body).getKeys()) {
            if (jwk instanceof ECKey ec && !ec.isPrivate() && Curve.P_256.equals(ec.getCurve())
                    && ec.getKeyID() != null) {
                byKid.put(ec.getKeyID(), ec.toPublicJWK());
            }
        }
        return byKid;
    }
}
