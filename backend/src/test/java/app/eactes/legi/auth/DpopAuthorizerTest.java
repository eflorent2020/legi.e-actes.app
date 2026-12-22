package app.eactes.legi.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.nimbusds.jose.jwk.Curve;

/**
 * Les sept contrôles d'un service (e-actes.app/DESIGN.md §2), pris dans l'ordre : le schéma {@code DPoP},
 * l'en-tête JOSE du jeton avant toute clé, la signature par le JWKS, les claims, la preuve liée au
 * {@code cnf.jkt}, puis le scope et les rôles. Un jeton ou une preuve non conformes → {@code 401} ; un jeton
 * valable sans droit → {@code 403}.
 */
class DpopAuthorizerTest {

    private final TestClock clock = new TestClock();
    private final Eactes eactes = new Eactes(clock);
    private final FakeJwks jwks = new FakeJwks().publish(eactes.idpKey().toPublicJWK());
    private final DpopAuthorizer authorizer = eactes.authorizer(jwks);

    @AfterEach
    void stopIssuer() {
        jwks.close();
    }

    private AuthPrincipal accept(String token, String proof) {
        return authorizer.authenticate("DPoP " + token, List.of(proof), "POST", Eactes.MCP_URL);
    }

    /** Le seul défaut est dans le jeton : la preuve reste celle de ce jeton. */
    private void tokenDenied(int status, String token) throws Exception {
        Eactes.assertDenied(status, () -> accept(token, eactes.proof(token)));
    }

    @Test
    void acceptsTheReferenceClientAndHandsItsIdentityOver() throws Exception {
        String token = eactes.token();
        AuthPrincipal principal = accept(token, eactes.proof(token));
        assertEquals(Eactes.USER, principal.subject());
        assertEquals(Eactes.DEVICE, principal.device());
        assertEquals(1, jwks.hits(), "le JWKS est lu une fois, puis gardé dix minutes");
    }

    @Test
    void requiresADpopTokenNeverABearer() throws Exception {
        String token = eactes.token();
        for (String header : List.of("", "   ", "Bearer " + token, "Basic dXNlcjpzZWNyZXQ=", "DPoP",
                token, "DPoP   ")) {
            Eactes.assertDenied(401, () -> authorizer.authenticate(header, List.of(eactes.proof(token)),
                    "POST", Eactes.MCP_URL));
        }
        assertEquals(0, jwks.hits(), "aucune clé cherchée pour un jeton refusé d'emblée");
        // le schéma est insensible à la casse (RFC 7235) : « dpop » vaut comme « DPoP »
        assertEquals(Eactes.USER, authorizer.authenticate("dpop " + token, List.of(eactes.proof(token)),
                "POST", Eactes.MCP_URL).subject());
    }

    @Test
    void readsTheJoseHeaderBeforeAnyKey() throws Exception {
        String kid = eactes.idpKey().getKeyID();
        for (String header : List.of(
                "{\"alg\":\"none\",\"typ\":\"at+jwt\",\"kid\":\"" + kid + "\"}",
                "{\"alg\":\"HS256\",\"typ\":\"at+jwt\",\"kid\":\"" + kid + "\"}",
                "{\"alg\":\"RS256\",\"typ\":\"at+jwt\",\"kid\":\"" + kid + "\"}",
                "{\"alg\":\"ES512\",\"typ\":\"at+jwt\",\"kid\":\"" + kid + "\"}",
                "{\"alg\":\"ES256\",\"typ\":\"JWT\",\"kid\":\"" + kid + "\"}",
                "{\"alg\":\"ES256\",\"typ\":\"JWT\"}",
                "{\"alg\":\"ES256\",\"kid\":\"" + kid + "\"}")) {          // typ et kid manquants
            tokenDenied(401, Eactes.reheader(eactes.token(), header));
        }
        assertEquals(0, jwks.hits(), "ni none, ni HS256, ni typ ou kid absent ne déclenchent une recherche de clé");
    }

    @Test
    void ignoresAnEmbeddedKeyInTheTokenHeader() throws Exception {
        // la design (§2.2) : un jwk embarqué est ignoré, jamais suivi — c'est la clé du kid publié qui vérifie
        var attacker = Eactes.key("cle-de-l-attaquant", Curve.P_256);
        String token = eactes.token(attacker, eactes.idpKey().getKeyID(), b -> b);
        String header = "{\"alg\":\"ES256\",\"typ\":\"at+jwt\",\"kid\":\"" + eactes.idpKey().getKeyID()
                + "\",\"jwk\":" + attacker.toPublicJWK().toJSONString() + "}";
        tokenDenied(401, Eactes.reheader(token, header));
        assertEquals(1, jwks.hits(), "la recherche de clé va au JWKS de l'émetteur, pas au jwk de l'en-tête");
    }

    @Test
    void requiresThePublishedKeyAndAGenuineSignature() throws Exception {
        // un kid que l'émetteur ne publie pas
        tokenDenied(401, eactes.token(eactes.idpKey(), "kid-retire", b -> b));
        // signé par une autre clé que celle du kid publié
        var other = Eactes.key("cle-etrangere", Curve.P_256);
        tokenDenied(401, eactes.token(other, eactes.idpKey().getKeyID(), b -> b));
        // et un jeu de clés vide : rien à vérifier
        jwks.publishRaw("{\"keys\":[]}");
        tokenDenied(401, eactes.token(eactes.idpKey(), other.getKeyID(), b -> b));
    }

    @Test
    void checksIssuerAudienceAndWindows() throws Exception {
        tokenDenied(401, eactes.token(b -> b.issuer("https://api.e-actes.fr")));
        tokenDenied(401, eactes.token(b -> b.claim("iss", null)));
        tokenDenied(401, eactes.token(b -> b.audience("https://ocr.e-actes.app")));
        tokenDenied(401, eactes.token(b -> b.claim("aud", null)));
        tokenDenied(401, eactes.token(b -> b.claim("client_id", "autre-client")));
        tokenDenied(401, eactes.token(b -> b.claim("sub", null)));
        tokenDenied(401, eactes.token(b -> b.claim("sid", null)));

        // exp et nbf, avec soixante secondes de tolérance d'horloge au plus
        tokenDenied(401, eactes.token(b -> b.expirationTime(Date.from(clock.instant().minus(Duration.ofSeconds(61))))));
        tokenDenied(401, eactes.token(b -> b.claim("exp", null)));
        tokenDenied(401, eactes.token(b -> b.notBeforeTime(Date.from(clock.instant().plus(Duration.ofSeconds(61))))));

        // la tolérance joue dans les deux sens : une preuve fraîche accompagne le jeton, comme le desktop
        String expiring = eactes.token(b -> b.expirationTime(Date.from(clock.instant().plus(Duration.ofSeconds(30)))));
        clock.advance(Duration.ofSeconds(80));
        assertNotNull(accept(expiring, eactes.proof(expiring)), "exp + 60 s : encore accepté");

        String later = eactes.token(b -> b.notBeforeTime(Date.from(clock.instant().plus(Duration.ofSeconds(30)))));
        clock.advance(Duration.ofSeconds(10));
        assertNotNull(accept(later, eactes.proof(later)), "nbf - 60 s : déjà accepté");

        // un jeton multimédiaire d'audiences vaut si la ressource y figure
        String multi = eactes.token(b -> b.audience(List.of("https://ocr.e-actes.app", Eactes.RESOURCE)));
        assertNotNull(accept(multi, eactes.proof(multi)));
    }

    @Test
    void bindsTheProofToTheKeyTheTokenNames() throws Exception {
        String token = eactes.token();
        // la preuve est conforme mais signée par une autre clé que cnf.jkt
        var otherKey = Eactes.key("autre-cle-dpop", Curve.P_256);
        Eactes.assertDenied(401, () -> authorizer.authenticate("DPoP " + token,
                List.of(eactes.proof(otherKey, otherKey, "POST", Eactes.MCP_URL, token, b -> b)),
                "POST", Eactes.MCP_URL));
        // pas de preuve du tout, ou un jeton qui ne lie aucune clé
        Eactes.assertDenied(401, () -> authorizer.authenticate("DPoP " + token, List.of(), "POST", Eactes.MCP_URL));
        tokenDenied(401, eactes.token(b -> b.claim("cnf", null)));
        tokenDenied(401, eactes.token(b -> b.claim("cnf", Map.of("x", "y"))));
    }

    @Test
    void requiresTheServiceScopeAndAnAdmittedRole() throws Exception {
        tokenDenied(403, eactes.token(b -> b.claim("scope", "ocr:convert")));
        tokenDenied(403, eactes.token(b -> b.claim("scope", null)));
        tokenDenied(403, eactes.token(b -> b.claim("scope", "")));
        tokenDenied(403, eactes.token(b -> b.claim("scope", 42)));
        tokenDenied(403, eactes.token(b -> b.claim("roles", List.of("USER"))));
        tokenDenied(403, eactes.token(b -> b.claim("roles", null)));
        tokenDenied(403, eactes.token(b -> b.claim("roles", "CUSTOMER")));

        // un scope multiple contenant le nôtre et un rôle admis : accepté
        String granted = eactes.token(b -> b.claim("scope", "ocr:convert " + Eactes.SCOPE)
                .claim("roles", List.of("USER", "FREEBIE")));
        assertEquals(Eactes.DEVICE, accept(granted, eactes.proof(granted)).device());
    }

    @Test
    void failsClosedWhenTheIssuerCannotBeReached() throws Exception {
        jwks.status(503);
        // un authorizer neuf n'a aucune clé en cache : rien ne peut être vérifié
        DpopAuthorizer cold = eactes.authorizer(jwks);
        tokenDenied(401, eactes.token());
        assertTrue(jwks.hits() >= 1, "l'émetteur a bien été interrogé, sans clé de repli");
    }
}
