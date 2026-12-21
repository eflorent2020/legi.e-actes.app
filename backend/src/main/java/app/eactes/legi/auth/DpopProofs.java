package app.eactes.legi.auth;

import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * La preuve DPoP qui accompagne le jeton (e-actes.app/DESIGN.md §2.5, RFC 9449) : elle prouve que l'appelant
 * possède la clé privée à laquelle le jeton est lié. Seule une preuve {@code ES256} signée par une clé publique
 * P-256 est acceptée ; le {@code jti} ne sert qu'une fois.
 *
 * Les {@code jti} déjà vus vivent en mémoire {@link #REPLAY} (5 min, au-delà de la fenêtre de {@code iat}). Un
 * {@code jti} n'y entre qu'une fois la preuve entièrement vérifiée, liaison {@code cnf.jkt} comprise : il faut donc
 * le jeton <em>et</em> sa clé privée pour le remplir. Le jeu est borné ({@code maxSeen}) : plein, il refuse
 * (fermé, jamais ouvert) jusqu'à la prochaine purge des {@code jti} périmés.
 */
final class DpopProofs {

    static final Duration MAX_AGE = Duration.ofSeconds(60);
    static final Duration REPLAY = Duration.ofMinutes(5);
    private static final int MAX_LENGTH = 4096;
    /** Un jti est un identifiant aléatoire (RFC 9449 §4.2) : 256 caractères suffisent, et bornent la mémoire. */
    private static final int MAX_JTI = 256;
    private static final int MAX_SEEN = 50_000;
    private static final Duration PRUNE_AFTER = Duration.ofMinutes(1);
    private static final JOSEObjectType DPOP = new JOSEObjectType("dpop+jwt");

    private final Clock clock;
    /** jti -> moment où il peut être oublié. */
    private final Map<String, Instant> seen = new ConcurrentHashMap<>();
    private final int maxSeen;
    private Instant prunedAt = Instant.EPOCH;

    DpopProofs(Clock clock) {
        this(clock, MAX_SEEN);
    }

    DpopProofs(Clock clock, int maxSeen) {
        this.clock = clock;
        this.maxSeen = maxSeen;
    }

    /**
     * @param headerValues les valeurs de l'en-tête {@code DPoP} (une seule)
     * @param method       la méthode HTTP de la requête (htm attendu)
     * @param url          l'URL externe de la requête, sans query ni fragment (htu attendu)
     * @param tokenHash    {@code base64url(sha256(jeton d'accès))} (ath attendu)
     * @param boundKey     le {@code cnf.jkt} du jeton : l'empreinte RFC 7638 attendue de la clé de la preuve
     */
    void verify(List<String> headerValues, String method, String url, String tokenHash, String boundKey) {
        SignedJWT jwt = parse(onlyProof(headerValues));
        JWSHeader header = jwt.getHeader();
        if (!DPOP.equals(header.getType()) || !JWSAlgorithm.ES256.equals(header.getAlgorithm())) {
            throw AccessDeniedException.invalidToken("preuve: typ doit être dpop+jwt et alg ES256");
        }
        ECKey key = publicP256(header.getJWK());
        signed(jwt, key);
        JWTClaimsSet claims = claims(jwt);
        String jti = claims.getJWTID();
        if (jti == null || jti.isBlank() || jti.length() > MAX_JTI) {
            throw AccessDeniedException.invalidToken("preuve: jti absent");
        }
        if (!method.equals(string(claims, "htm")) || !url.equals(string(claims, "htu"))) {
            throw AccessDeniedException.invalidToken("preuve: htm/htu différents de cette requête");
        }
        Instant now = clock.instant();
        Date iat = claims.getIssueTime();
        if (iat == null || Duration.between(iat.toInstant(), now).abs().compareTo(MAX_AGE) > 0) {
            throw AccessDeniedException.invalidToken("preuve: iat trop éloigné");
        }
        if (!tokenHash.equals(string(claims, "ath"))) {
            throw AccessDeniedException.invalidToken("preuve: ath différent du jeton présenté");
        }
        if (!boundKey.equals(thumbprint(key))) {
            throw AccessDeniedException.invalidToken("preuve signée par une autre clé que cnf.jkt");
        }
        remember(jti, now);
    }

    /** Le jti d'une preuve désormais acceptée : refusé s'il a déjà servi, ou si le jeu est plein. */
    private void remember(String jti, Instant now) {
        forgetOldProofs(now);
        if (seen.size() >= maxSeen) {
            throw AccessDeniedException.invalidToken("preuve: jeu anti-rejeu plein");
        }
        if (seen.putIfAbsent(jti, now.plus(REPLAY)) != null) {
            throw AccessDeniedException.invalidToken("preuve: déjà utilisée (jti)");
        }
    }

    private static String thumbprint(ECKey key) {
        try {
            return key.computeThumbprint().toString();
        } catch (JOSEException e) {
            throw AccessDeniedException.invalidToken("preuve: empreinte de clé impossible");
        }
    }

    private static String onlyProof(List<String> headerValues) {
        if (headerValues == null || headerValues.isEmpty()) {
            throw AccessDeniedException.invalidToken("en-tête DPoP absent");
        }
        if (headerValues.size() > 1) {
            throw AccessDeniedException.invalidToken("plusieurs en-têtes DPoP");
        }
        return headerValues.get(0);
    }

    private static SignedJWT parse(String proof) {
        if (proof == null || proof.isBlank() || proof.length() > MAX_LENGTH) {
            throw AccessDeniedException.invalidToken("preuve absente ou trop longue");
        }
        try {
            return SignedJWT.parse(proof);
        } catch (ParseException e) {
            throw AccessDeniedException.invalidToken("preuve illisible");
        }
    }

    private static ECKey publicP256(JWK jwk) {
        if (!(jwk instanceof ECKey ec) || jwk.isPrivate() || !Curve.P_256.equals(ec.getCurve())) {
            throw AccessDeniedException.invalidToken("preuve: jwk doit être une clé publique P-256");
        }
        return ec;
    }

    private static void signed(SignedJWT jwt, ECKey key) {
        try {
            if (!jwt.verify(new ECDSAVerifier(key))) {
                throw AccessDeniedException.invalidToken("preuve: signature invalide");
            }
        } catch (JOSEException e) {
            throw AccessDeniedException.invalidToken("preuve: signature invalide");
        }
    }

    private static JWTClaimsSet claims(SignedJWT jwt) {
        try {
            return jwt.getJWTClaimsSet();
        } catch (ParseException e) {
            throw AccessDeniedException.invalidToken("preuve: claims illisibles");
        }
    }

    private static String string(JWTClaimsSet claims, String name) {
        try {
            return claims.getStringClaim(name);
        } catch (ParseException e) {
            throw AccessDeniedException.invalidToken("preuve: " + name + " n'est pas une chaîne");
        }
    }

    /**
     * Le {@code jti} d'une preuve plus assez récente pour être acceptée ne protège plus : il peut sortir du jeu.
     * Une purge par minute au plus, jamais à chaque requête — même jeu plein.
     */
    private synchronized void forgetOldProofs(Instant now) {
        if (now.isAfter(prunedAt.plus(PRUNE_AFTER))) {
            seen.values().removeIf(until -> until.isBefore(now));
            prunedAt = now;
        }
    }

    /** Le nombre de {@code jti} retenus (contrôle du jeu anti-rejeu). */
    int tracked() {
        return seen.size();
    }
}
