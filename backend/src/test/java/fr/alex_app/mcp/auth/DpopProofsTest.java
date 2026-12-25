package fr.alex_app.mcp.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;

/**
 * La preuve DPoP seule (e-actes.app/DESIGN.md §2.5) : {@code typ} {@code dpop+jwt} et {@code alg} ES256, une clé
 * publique P-256 embarquée, une signature qui tient avec cette clé, {@code htm} et {@code htu} de cette requête,
 * un {@code iat} dans les soixante secondes, un {@code ath} qui hache le jeton présenté, un {@code jti} servi une
 * seule fois. Toute déviation est un {@code 401} ; le motif reste dans l'exception, jamais dans la réponse.
 */
class DpopProofsTest {

    private final TestClock clock = new TestClock();
    private final Eactes eactes = new Eactes(clock);
    private final DpopProofs proofs = new DpopProofs(clock);
    private final String token = "eyJhbGciOiJFUzI1NiJ9.eyJzdWIiOiJ1cyJ9.9Zm3signature";
    private final String ath = DpopAuthorizer.sha256(token);
    private final String jkt;

    DpopProofsTest() throws Exception {
        this.jkt = eactes.deviceKey().computeThumbprint().toString();
    }

    /** Une preuve conforme pour ce POST /mcp et ce jeton, telle que le desktop l'enverrait. */
    private String proof() throws Exception {
        return eactes.proof(token);
    }

    private void verify(String proof) throws Exception {
        proofs.verify(List.of(proof), "POST", Eactes.MCP_URL, ath, jkt);
    }

    /** Une preuve dont l'en-tête est remplacé (alg, typ, jwk) ; sa signature ne correspond plus, c'est le propos. */
    private void deniedHeader(String headerJson) throws Exception {
        String proof = proof();
        Eactes.assertDenied(401, () -> proofs.verify(List.of(Eactes.reheader(proof, headerJson)),
                "POST", Eactes.MCP_URL, ath, jkt));
    }

    @Test
    void acceptsOnlyAProofSignedByTheKeyTheTokenIsBoundTo() throws Exception {
        proofs.verify(List.of(proof()), "POST", Eactes.MCP_URL, ath, jkt);
        String otherJkt = Eactes.key("autre-appareil", Curve.P_256).computeThumbprint().toString();
        Eactes.assertDenied(401, () -> proofs.verify(List.of(proof()), "POST", Eactes.MCP_URL, ath, otherJkt));
    }

    @Test
    void aProofOfTheWrongKeyNeverEntersTheReplaySet() throws Exception {
        // qui a volé le jeton sans sa clé signe ses preuves avec la sienne : elles ne remplissent pas le jeu
        var thief = Eactes.key("voleur", Curve.P_256);
        for (int i = 0; i < 3; i++) {
            String stolen = eactes.proof(thief, thief, "POST", Eactes.MCP_URL, token, b -> b);
            Eactes.assertDenied(401, () -> proofs.verify(List.of(stolen), "POST", Eactes.MCP_URL, ath, jkt));
        }
        assertEquals(0, proofs.tracked());
    }

    @Test
    void refusesWhenTheReplaySetIsFullUntilExpiredJtisArePurged() throws Exception {
        DpopProofs small = new DpopProofs(clock, 2);
        small.verify(List.of(proof()), "POST", Eactes.MCP_URL, ath, jkt);
        small.verify(List.of(proof()), "POST", Eactes.MCP_URL, ath, jkt);
        Eactes.assertDenied(401, () -> small.verify(List.of(proof()), "POST", Eactes.MCP_URL, ath, jkt));
        assertEquals(2, small.tracked(), "plein : fermé, le jeu ne grossit pas");

        clock.advance(Duration.ofMinutes(6));
        small.verify(List.of(proof()), "POST", Eactes.MCP_URL, ath, jkt);
        assertEquals(1, small.tracked());
    }

    @Test
    void refusesAnOversizedJti() throws Exception {
        Eactes.assertDenied(401, () -> proofs.verify(
                List.of(eactes.proof("POST", Eactes.MCP_URL, token, b -> b.jwtID("j".repeat(257)))),
                "POST", Eactes.MCP_URL, ath, jkt));
    }

    @Test
    void requiresExactlyOneProofHeader() throws Exception {
        Eactes.assertDenied(401, () -> proofs.verify(List.of(), "POST", Eactes.MCP_URL, ath, jkt));
        Eactes.assertDenied(401, () -> proofs.verify(null, "POST", Eactes.MCP_URL, ath, jkt));
        Eactes.assertDenied(401, () -> proofs.verify(List.of("  "), "POST", Eactes.MCP_URL, ath, jkt));
        Eactes.assertDenied(401, () -> proofs.verify(List.of("pas.un.jwt"), "POST", Eactes.MCP_URL, ath, jkt));
        Eactes.assertDenied(401, () -> proofs.verify(List.of(proof(), proof()), "POST", Eactes.MCP_URL, ath, jkt));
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
        deniedHeader("{\"typ\":\"dpop+jwt\",\"alg\":\"ES256\",\"jwk\":" + eactes.deviceKey().toJSONString() + "}");
        var rsa = new RSAKeyGenerator(2048).keyID("rsa-1").generate();
        deniedHeader("{\"typ\":\"dpop+jwt\",\"alg\":\"ES256\",\"jwk\":" + rsa.toPublicJWK().toJSONString() + "}");

        // une clé d'une autre courbe : refusée avant toute vérification de signature
        var p384 = Eactes.key("p384", Curve.P_384);
        Eactes.assertDenied(401, () -> proofs.verify(
                List.of(eactes.proof(eactes.deviceKey(), p384, "POST", Eactes.MCP_URL, token, b -> b)),
                "POST", Eactes.MCP_URL, ath, jkt));
    }

    @Test
    void theSignatureMustComeFromTheEmbeddedKey() throws Exception {
        var other = Eactes.key("autre-cle", Curve.P_256);
        Eactes.assertDenied(401, () -> proofs.verify(   // signée par une autre clé que celle qu'elle publie
                List.of(eactes.proof(other, eactes.deviceKey(), "POST", Eactes.MCP_URL, token, b -> b)),
                "POST", Eactes.MCP_URL, ath, jkt));
        Eactes.assertDenied(401, () -> proofs.verify(   // et publieuse d'une clé qui n'est pas celle du jeton
                List.of(eactes.proof(eactes.deviceKey(), other, "POST", Eactes.MCP_URL, token, b -> b)),
                "POST", Eactes.MCP_URL, ath, jkt));
    }

    @Test
    void bindsTheRequestMethodAndTheExternalUrl() throws Exception {
        Eactes.assertDenied(401, () -> proofs.verify(List.of(eactes.proof("GET", Eactes.MCP_URL, token, b -> b)),
                "POST", Eactes.MCP_URL, ath, jkt));
        for (String htu : List.of(Eactes.MCP_URL + "?id=1", "http://legi-api:8080/mcp",
                "https://api.legi.e-actes.app/mcp", "https://mcp.e-actes.app")) {
            String proof = eactes.proof("POST", htu, token, b -> b);
            Eactes.assertDenied(401, () -> proofs.verify(List.of(proof), "POST", Eactes.MCP_URL, ath, jkt));
        }
    }

    @Test
    void acceptsAnIatWithinSixtySeconds() throws Exception {
        verify(eactes.proof(clock.instant().minusSeconds(59), token));
        Eactes.assertDenied(401, () -> proofs.verify(
                List.of(eactes.proof(clock.instant().plusSeconds(61), token)), "POST", Eactes.MCP_URL, ath, jkt));
        Eactes.assertDenied(401, () -> proofs.verify(
                List.of(eactes.proof("POST", Eactes.MCP_URL, token, b -> b.issueTime(null))),
                "POST", Eactes.MCP_URL, ath, jkt));
    }

    @Test
    void bindsTheAccessTokenItWasGivenFor() throws Exception {
        Eactes.assertDenied(401, () -> proofs.verify(
                List.of(eactes.proof("POST", Eactes.MCP_URL, token, b -> b.claim("ath", "un-autre-hash"))),
                "POST", Eactes.MCP_URL, ath, jkt));
        Eactes.assertDenied(401, () -> proofs.verify(
                List.of(eactes.proof("POST", Eactes.MCP_URL, token, b -> b.claim("ath", null))),
                "POST", Eactes.MCP_URL, ath, jkt));
        // la preuve porte le hash d'un autre jeton que celui présenté
        Eactes.assertDenied(401, () -> proofs.verify(List.of(proof()), "POST", Eactes.MCP_URL,
                DpopAuthorizer.sha256(token + "-modifier"), jkt));
    }

    @Test
    void requiresAUniqueNonEmptyJti() throws Exception {
        Eactes.assertDenied(401, () -> proofs.verify(
                List.of(eactes.proof("POST", Eactes.MCP_URL, token, b -> b.jwtID(null))), "POST", Eactes.MCP_URL, ath, jkt));
        Eactes.assertDenied(401, () -> proofs.verify(
                List.of(eactes.proof("POST", Eactes.MCP_URL, token, b -> b.jwtID("  "))), "POST", Eactes.MCP_URL, ath, jkt));
    }

    @Test
    void refusesAProofItHasAlreadySeenAndForgetsItAfterFiveMinutes() throws Exception {
        String proof = proof();
        verify(proof);
        Eactes.assertDenied(401, () -> verify(proof));
        assertEquals(1, proofs.tracked());

        clock.advance(Duration.ofSeconds(45));
        Eactes.assertDenied(401, () -> verify(proof));

        // la preuve n'a plus de valeur hors de sa fenêtre d'iat : son jti peut sortir du jeu
        clock.advance(Duration.ofMinutes(6));
        verify(proof());
        assertEquals(1, proofs.tracked(), "les jti périmés sont oubliés, le jeu reste borné");
    }
}
