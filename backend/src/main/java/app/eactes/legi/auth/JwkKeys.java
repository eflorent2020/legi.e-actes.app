package app.eactes.legi.auth;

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

    private Map<String, ECKey> keys = Map.of();
    private Instant fetchedAt = Instant.EPOCH;
    private Instant lastAttempt = Instant.EPOCH;

    JwkKeys(URI url, HttpClient http, Clock clock) {
        this.url = url;
        this.http = http;
        this.clock = clock;
    }

    /** La clé publique qui va avec ce {@code kid}, {@code null} si l'émetteur ne la publie pas (ou ne répond pas). */
    synchronized ECKey get(String kid) {
        Instant now = clock.instant();
        ECKey known = keys.get(kid);
        boolean stale = now.isAfter(fetchedAt.plus(CACHE));
        if (known != null && !stale) {
            return known;
        }
        if (now.isBefore(lastAttempt.plus(RELOAD))) {
            return known; // déjà rechargé il y a moins d'une minute : l'ancienne clé éventuellement, sinon refus
        }
        lastAttempt = now;
        if (fetch(now)) {
            return keys.get(kid);
        }
        return known;
    }

    /** @return true quand le JWKS a répondu un jeu de clés analysable */
    private boolean fetch(Instant now) {
        try {
            HttpRequest request = HttpRequest.newBuilder(url).timeout(TIMEOUT).GET().build();
            HttpResponse<String> res = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) {
                log.warn("jwks: {} -> HTTP {}", url, res.statusCode());
                return false;
            }
            String body = res.body();
            if (body.length() > MAX_BODY) {
                log.warn("jwks: {} -> réponse trop volumineuse ({} octets)", url, body.length());
                return false;
            }
            Map<String, ECKey> parsed = parse(body);
            this.keys = parsed;
            this.fetchedAt = now;
            log.info("jwks: {} clés publiques de l'émetteur chargées", parsed.size());
            return true;
        } catch (Exception e) {
            log.warn("jwks: {} -> {}", url, e.toString());
            return false;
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
