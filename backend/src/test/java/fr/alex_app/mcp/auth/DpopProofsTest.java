package fr.alex_app.mcp.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;

/**
 * La preuve DPoP seule (alex-app.fr DESIGN.md §2.5) : {@code typ} {@code dpop+jwt} et {@code alg} ES256, une clé
 * publique P-256 embarquée, une signature qui tient avec cette clé, {@code htm} et {@code htu} de cette requête,
 * un {@code iat} dans les soixante secondes, un {@code ath} qui hache le jeton présenté, un {@code jti} servi une
 * seule fois. Toute déviation est un {@code 401} ; le motif reste dans l'exception, jamais dans la réponse.
 */
class DpopProofsTest {

    private final TestClock clock = new TestClock();
    private final Alex alex = new Alex(clock);
    private final DpopProofs proofs = new DpopProofs(clock);
    private final String token = "eyJhbGciOiJFUzI1NiJ9.eyJzdWIiOiJ1cyJ9.9Zm3signature";
    private final String ath = DpopAuthorizer.sha256(token);
    private final String jkt;

    DpopProofsTest() throws Exception {
        this.jkt = alex.deviceKey().computeThumbprint().toString();
    }

    /** Une preuve conforme pour ce POST /mcp et ce jeton, telle que le desktop l'enverrait. */
    private String proof() throws Exception {
        return alex.proof(token);
    }

    private void verify(String proof) throws Exception {
        proofs.verify(List.of(proof), "POST", Alex.MCP_URL, ath, jkt);
    }

    /** Une preuve dont l'en-tête est remplacé (alg, typ, jwk) ; sa signature ne correspond plus, c'est le propos. */
    private void deniedHeader(String headerJson) throws Exception {
        String proof = proof();
        Alex.assertDenied(401, () -> proofs.verify(List.of(Alex.reheader(proof, headerJson)),
                "POST", Alex.MCP_URL, ath, jkt));
    }

    @Test
    void acceptsOnlyAProofSignedByTheKeyTheTokenIsBoundTo() throws Exception {
        proofs.verify(List.of(proof()), "POST", Alex.MCP_URL, ath, jkt);
        String otherJkt = Alex.key("autre-appareil", Curve.P_256).computeThumbprint().toString();
        Alex.assertDenied(401, () -> proofs.verify(List.of(proof()), "POST", Alex.MCP_URL, ath, otherJkt));
    }

    @Test
    void aProofOfTheWrongKeyNeverEntersTheReplaySet() throws Exception {
        // qui a volé le jeton sans sa clé signe ses preuves avec la sienne : elles ne remplissent pas le jeu
        var thief = Alex.key("voleur", Curve.P_256);
        for (int i = 0; i < 3; i++) {
            String stolen = alex.proof(thief, thief, "POST", Alex.MCP_URL, token, b -> b);
            Alex.assertDenied(401, () -> proofs.verify(List.of(stolen), "POST", Alex.MCP_URL, ath, jkt));
        }
        assertEquals(0, proofs.tracked());
    }

    @Test
    void refusesWhenTheReplaySetIsFullUntilExpiredJtisArePurged() throws Exception {
        DpopProofs small = new DpopProofs(clock, 2);
        small.verify(List.of(proof()), "POST", Alex.MCP_URL, ath, jkt);
        small.verify(List.of(proof()), "POST", Alex.MCP_URL, ath, jkt);
        Alex.assertDenied(401, () -> small.verify(List.of(proof()), "POST", Alex.MCP_URL, ath, jkt));
        assertEquals(2, small.tracked(), "plein : fermé, le jeu ne grossit pas");

        clock.advance(Duration.ofMinutes(6));
        small.verify(List.of(proof()), "POST", Alex.MCP_URL, ath, jkt);
        assertEquals(1, small.tracked());
    }

    @Test
    void refusesAnOversizedJti() throws Exception {
        Alex.assertDenied(401, () -> proofs.verify(
                List.of(alex.proof("POST", Alex.MCP_URL, token, b -> b.jwtID("j".repeat(257)))),
                "POST", Alex.MCP_URL, ath, jkt));
    }

    @Test
    void requiresExactlyOneProofHeader() throws Exception {
        Alex.assertDenied(401, () -> proofs.verify(List.of(), "POST", Alex.MCP_URL, ath, jkt));
        Alex.assertDenied(401, () -> proofs.verify(null, "POST", Alex.MCP_URL, ath, jkt));
        Alex.assertDenied(401, () -> proofs.verify(List.of("  "), "POST", Alex.MCP_URL, ath, jkt));
        Alex.assertDenied(401, () -> proofs.verify(List.of("pas.un.jwt"), "POST", Alex.MCP_URL, ath, jkt));
        Alex.assertDenied(401, () -> proofs.verify(List.of(proof(), proof()), "POST", Alex.MCP_URL, ath, jkt));
    }

    @Test
    void acceptsOnlyADpopJwtSignedWithEs256() throws Exception {
        deniedHeader("{\"typ\":\"JWT\",\"alg\":\"ES256\"}");
        deniedHeader("{\"typ\":\"dpop+jwt\",\"alg\":\"none\"}");
        deniedHeader("{\"typ\":\"dpop+jwt\",\"alg\":\"HS256\"}");
        deniedHeader("{\"typ\":\"dpop+jwt\",\"alg\":\"RS256\"}");
        deniedHeader("{\"typ\":\"dpop+jwt\",\"alg\":\"ES512\"}");
        deniedHeader("{\"alg\":\"ES256\"}");
    }

    @Test
    void requiresAPublicP256KeyInTheHeader() throws Exception {
        deniedHeader("{\"typ\":\"dpop+jwt\",\"alg\":\"ES256\"}");   // aucune clé embarquée
        deniedHeader("{\"typ\":\"dpop+jwt\",\"alg\":\"ES256\",\"jwk\":" + alex.deviceKey().toJSONString() + "}");
        var rsa = new RSAKeyGenerator(2048).keyID("rsa-1").generate();
        deniedHeader("{\"typ\":\"dpop+jwt\",\"alg\":\"ES256\",\"jwk\":" + rsa.toPublicJWK().toJSONString() + "}");

        // une clé d'une autre courbe : refusée avant toute vérification de signature
        var p384 = Alex.key("p384", Curve.P_384);
        Alex.assertDenied(401, () -> proofs.verify(
                List.of(alex.proof(alex.deviceKey(), p384, "POST", Alex.MCP_URL, token, b -> b)),
                "POST", Alex.MCP_URL, ath, jkt));
    }

    @Test
    void theSignatureMustComeFromTheEmbeddedKey() throws Exception {
        var other = Alex.key("autre-cle", Curve.P_256);
        Alex.assertDenied(401, () -> proofs.verify(   // signée par une autre clé que celle qu'elle publie
                List.of(alex.proof(other, alex.deviceKey(), "POST", Alex.MCP_URL, token, b -> b)),
                "POST", Alex.MCP_URL, ath, jkt));
        Alex.assertDenied(401, () -> proofs.verify(   // et publieuse d'une clé qui n'est pas celle du jeton
                List.of(alex.proof(alex.deviceKey(), other, "POST", Alex.MCP_URL, token, b -> b)),
                "POST", Alex.MCP_URL, ath, jkt));
    }

    @Test
    void bindsTheRequestMethodAndTheExternalUrl() throws Exception {
        Alex.assertDenied(401, () -> proofs.verify(List.of(alex.proof("GET", Alex.MCP_URL, token, b -> b)),
                "POST", Alex.MCP_URL, ath, jkt));
        for (String htu : List.of(Alex.MCP_URL + "?id=1", "http://legi-api:8080/mcp",
                "https://api.mcp.alex-app.fr/mcp", "https://mcp.alex-app.fr")) {
            String proof = alex.proof("POST", htu, token, b -> b);
            Alex.assertDenied(401, () -> proofs.verify(List.of(proof), "POST", Alex.MCP_URL, ath, jkt));
        }
    }

    @Test
    void acceptsAnIatWithinSixtySeconds() throws Exception {
        verify(alex.proof(clock.instant().minusSeconds(59), token));
        Alex.assertDenied(401, () -> proofs.verify(
                List.of(alex.proof(clock.instant().plusSeconds(61), token)), "POST", Alex.MCP_URL, ath, jkt));
        Alex.assertDenied(401, () -> proofs.verify(
                List.of(alex.proof("POST", Alex.MCP_URL, token, b -> b.issueTime(null))),
                "POST", Alex.MCP_URL, ath, jkt));
    }

    @Test
    void bindsTheAccessTokenItWasGivenFor() throws Exception {
        Alex.assertDenied(401, () -> proofs.verify(
                List.of(alex.proof("POST", Alex.MCP_URL, token, b -> b.claim("ath", "un-autre-hash"))),
                "POST", Alex.MCP_URL, ath, jkt));
        Alex.assertDenied(401, () -> proofs.verify(
                List.of(alex.proof("POST", Alex.MCP_URL, token, b -> b.claim("ath", null))),
                "POST", Alex.MCP_URL, ath, jkt));
        // la preuve porte le hash d'un autre jeton que celui présenté
        Alex.assertDenied(401, () -> proofs.verify(List.of(proof()), "POST", Alex.MCP_URL,
                DpopAuthorizer.sha256(token + "-modifier"), jkt));
    }

    @Test
    void requiresAUniqueNonEmptyJti() throws Exception {
        Alex.assertDenied(401, () -> proofs.verify(
                List.of(alex.proof("POST", Alex.MCP_URL, token, b -> b.jwtID(null))), "POST", Alex.MCP_URL, ath, jkt));
        Alex.assertDenied(401, () -> proofs.verify(
                List.of(alex.proof("POST", Alex.MCP_URL, token, b -> b.jwtID("  "))), "POST", Alex.MCP_URL, ath, jkt));
    }

    @Test
    void refusesAProofItHasAlreadySeenAndForgetsItAfterFiveMinutes() throws Exception {
        String proof = proof();
        verify(proof);
        Alex.assertDenied(401, () -> verify(proof));
        assertEquals(1, proofs.tracked());

        clock.advance(Duration.ofSeconds(45));
        Alex.assertDenied(401, () -> verify(proof));

        // la preuve n'a plus de valeur hors de sa fenêtre d'iat : son jti peut sortir du jeu
        clock.advance(Duration.ofMinutes(6));
        verify(proof());
        assertEquals(1, proofs.tracked(), "les jti périmés sont oubliés, le jeu reste borné");
    }
}
