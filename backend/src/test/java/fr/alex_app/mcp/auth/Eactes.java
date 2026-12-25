package fr.alex_app.mcp.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.function.Executable;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * L'émetteur et son client de référence, tels que la design les décrit (e-actes.app/DESIGN.md §1 et §2) : de
 * vrais jetons d'accès {@code at+jwt} signés ES256 par la clé de l'API, liés par {@code cnf.jkt} à la clé DPoP
 * du desktop, et de vraies preuves {@code dpop+jwt} signées par cette clé. Une horloge unique au test et à
 * l'objet vérifié : les scénarios décalent le temps, ils ne l'attendent pas.
 */
final class Eactes {

    static final String ISSUER = "https://api.e-actes.app";
    static final String RESOURCE = "https://mcp.alex-app.fr";
    static final String SCOPE = "mcp:tools";
    static final String CLIENT_ID = "eactes-desktop";
    static final String USER = "6f1c9a2e-3f2b-4c1a-9e7d-5b8a2c1d4e6f";
    static final String DEVICE = "0d1b2c3d-4e5f-6a7b-8c9d-0e1f2a3b4c5d";
    /** L'URL externe du POST, telle que le client la voit derrière Caddy : le {@code htu} de ses preuves. */
    static final String MCP_URL = RESOURCE + "/mcp";
    static final Duration TTL = Duration.ofMinutes(5);
    static final List<String> ROLES = List.of("CUSTOMER", "FREEBIE");

    private final Clock clock;
    private final ECKey idp = key("e-actes-20261221T1000-abc", Curve.P_256);
    private final ECKey device = key("device-key", Curve.P_256);

    Eactes(Clock clock) {
        this.clock = clock;
    }

    /** La clé qui signe les jetons (l'API n'en publie que la moitié publique). */
    ECKey idpKey() {
        return idp;
    }

    /** La clé DPoP du client. */
    ECKey deviceKey() {
        return device;
    }

    /** L'empreinte RFC 7638 de la clé du client : ce que le jeton porte en {@code cnf.jkt}. */
    String jkt() throws Exception {
        return device.computeThumbprint().toString();
    }

    /** Un jeton qui passe tous les contrôles. */
    String token() throws Exception {
        return token(b -> b);
    }

    /** Un jeton dont les claims sont modifiés (expiration, émetteur, audience, scope, rôles, liens…). */
    String token(UnaryOperator<JWTClaimsSet.Builder> tweak) throws Exception {
        return token(idp, idp.getKeyID(), tweak);
    }

    /**
     * Un jeton signé par une autre clé, ou publié sous un {@code kid} que l'émetteur ne connaît pas : la
     * sérialisation reste correcte, c'est la vérification qui doit échouer.
     */
    String token(ECKey signedBy, String kid, UnaryOperator<JWTClaimsSet.Builder> tweak) throws Exception {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("at+jwt")).keyID(kid).build();
        return sign(new SignedJWT(header, tweak.apply(claims()).build()), signedBy);
    }

    /** Les claims d'un jeton d'accès e-actes, tels que les émet l'API (AccessTokenIssuer). */
    JWTClaimsSet.Builder claims() {
        Instant now = clock.instant();
        return new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject(USER)
                .audience(RESOURCE)
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now))
                .expirationTime(Date.from(now.plus(TTL)))
                .jwtID("at-" + UUID.randomUUID())
                .claim("client_id", CLIENT_ID)
                .claim("scope", SCOPE)
                .claim("roles", List.of("USER", "CUSTOMER"))
                .claim("sid", DEVICE)
                .claim("cnf", Map.of("jkt", jktOrNull()));
    }

    /** La preuve DPoP d'un POST /mcp de ce client, pour ce jeton. */
    String proof(String token) throws Exception {
        return proof("POST", MCP_URL, token, b -> b);
    }

    String proof(String htm, String htu, String token, UnaryOperator<JWTClaimsSet.Builder> tweak) throws Exception {
        return proof(device, device, htm, htu, token, tweak);
    }

    /** La preuve datée d'un autre instant (les fenêtres d'{@code iat}). */
    String proof(Instant iat, String token) throws Exception {
        return proof("POST", MCP_URL, token, b -> b.issueTime(Date.from(iat)));
    }

    /**
     * La preuve signée par une clé et publiant une autre clé dans son {@code jwk} (le cas « preuve signée par
     * une autre clé que son jwk »), avec ses claims modifiables.
     */
    String proof(ECKey signedBy, ECKey embedded, String htm, String htu, String token,
            UnaryOperator<JWTClaimsSet.Builder> tweak) throws Exception {
        JWSHeader.Builder header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("dpop+jwt"));
        if (embedded != null) {
            header.jwk(embedded.toPublicJWK());
        }
        return sign(new SignedJWT(header.build(), tweak.apply(proofClaims(htm, htu, token)).build()), signedBy);
    }

    private JWTClaimsSet.Builder proofClaims(String htm, String htu, String token) {
        return new JWTClaimsSet.Builder()
                .jwtID(UUID.randomUUID().toString())
                .claim("htm", htm)
                .claim("htu", htu)
                .issueTime(Date.from(clock.instant()))
                .claim("ath", DpopAuthorizer.sha256(token));
    }

    /** L'empreinte de la clé du client, ou un marqueur si elle n'est pas calculable (ne doit pas arriver). */
    private String jktOrNull() {
        try {
            return jkt();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sign(SignedJWT jwt, ECKey key) throws Exception {
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    /**
     * Remplace l'en-tête JOSE d'un jeton sans toucher au reste : le corps n'est plus signé par cette clé-là, ce
     * qui est le propos — un {@code alg} ou un {@code typ} refusé doit l'être avant toute recherche de clé.
     */
    static String reheader(String jwt, String headerJson) {
        String[] parts = jwt.split("\\.", -1);
        return Base64URL.encode(headerJson.getBytes(StandardCharsets.UTF_8)) + "." + parts[1]
                + (parts.length > 2 ? "." + parts[2] : ".");
    }

    static ECKey key(String kid, Curve curve) {
        try {
            return new ECKeyGenerator(curve).keyID(kid).generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- branchement des objets vérifiés

    DpopAuthorizer.Config config() {
        return new DpopAuthorizer.Config(ISSUER, RESOURCE, CLIENT_ID, SCOPE, ROLES);
    }

    DpopAuthorizer authorizer(FakeJwks jwks) {
        return authorizer(jwks, clock);
    }

    DpopAuthorizer authorizer(FakeJwks jwks, Clock keysClock) {
        HttpClient http = HttpClient.newHttpClient();
        JwkKeys keys = new JwkKeys(URI.create(jwks.url()), http, keysClock, Runnable::run);
        return new DpopAuthorizer(keys, new DpopProofs(clock), config(), clock);
    }

    JwkKeys keys(FakeJwks jwks, Clock keysClock) {
        return keys(jwks, keysClock, Runnable::run);
    }

    /** @param background où tourne la relecture d'un jeu périmé ({@code Runnable::run} : sur place, déterministe) */
    JwkKeys keys(FakeJwks jwks, Clock keysClock, java.util.concurrent.Executor background) {
        return new JwkKeys(URI.create(jwks.url()), HttpClient.newHttpClient(), keysClock, background);
    }

    /**
     * Le refus attendu : {@code 401} (jeton ou preuve non conformes) ou {@code 403} (jeton valable, accès
     * refusé). Le motif n'est comparé qu'ici — il ne sort jamais au client.
     */
    static void assertDenied(int status, Executable call) {
        AccessDeniedException e = assertThrows(AccessDeniedException.class, call);
        assertEquals(status, e.status(), () -> "statut attendu " + status + ", motif : " + e.getMessage());
    }
}
