package app.eactes.legi.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Le filtre tel que le conteneur l'appelle (e-actes.app/DESIGN.md §2) : {@code 401} avec
 * {@code WWW-Authenticate: DPoP error="invalid_token", algs="ES256"} quand le jeton ou la preuve manquent ou ne
 * sont pas conformes, {@code 403} avec {@code error="insufficient_scope"} quand le jeton est valable sans autoriser
 * ce service. Deux refus de natures différentes donnent la même réponse : rien ne dit quel contrôle a échoué, et
 * le jeton n'est jamais répété. Le {@code GET /mcp} (la carte) et le prévol CORS passent sans credential.
 */
class McpAuthFilterTest {

    /** La suite de la chaîne : son signalement dit si la requête a été autorisée à atteindre le serveur MCP. */
    private static final class RecordedChain implements FilterChain {
        private boolean called;

        @Override
        public void doFilter(ServletRequest request, ServletResponse response) {
            called = true;
        }
    }

    private final TestClock clock = new TestClock();
    private final Eactes eactes = new Eactes(clock);
    private final FakeJwks jwks = new FakeJwks().publish(eactes.idpKey().toPublicJWK());
    private final McpAuthFilter filter = new McpAuthFilter(eactes.authorizer(jwks));
    private final RecordedChain chain = new RecordedChain();

    @AfterEach
    void stopIssuer() {
        jwks.close();
    }

    /** Un POST /mcp vu de l'extérieur, tel que l'edge Caddy le transmet — le {@code htu} des preuves du client. */
    private MockHttpServletRequest post() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setScheme("https");
        request.setServerName("mcp.e-actes.app");
        request.setServerPort(443);
        request.setRemoteAddr("203.0.113.7");
        return request;
    }

    private MockHttpServletResponse serve(MockHttpServletRequest request) throws IOException, ServletException {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    /** Un POST /mcp du desktop : jeton d'accès et preuve DPoP de cette requête. */
    private MockHttpServletRequest authorized() throws Exception {
        String token = eactes.token();
        MockHttpServletRequest request = post();
        request.addHeader("Authorization", "DPoP " + token);
        request.addHeader("DPoP", eactes.proof(token));
        return request;
    }

    @Test
    void letsAnAuthorizedCallThroughWithItsIdentityOnTheRequest() throws Exception {
        MockHttpServletRequest request = authorized();
        MockHttpServletResponse response = serve(request);

        assertTrue(chain.called, "la requête atteint le serveur MCP");
        assertEquals(200, response.getStatus());
        assertEquals(Eactes.USER, AuthPrincipal.from(request).subject());
        assertEquals(Eactes.DEVICE, AuthPrincipal.from(request).device());
        assertFalse(response.getContentAsString().contains("error"));
    }

    @Test
    void challengesACallWithoutATokenOrWithoutAProof() throws Exception {
        MockHttpServletResponse nothing = serve(post());
        assertEquals(401, nothing.getStatus());
        assertEquals("DPoP error=\"invalid_token\", algs=\"ES256\"", nothing.getHeader("WWW-Authenticate"));
        assertEquals("no-store", nothing.getHeader("Cache-Control"));
        assertTrue(nothing.getContentAsString().startsWith("{\"error\":\"invalid_token\""));
        assertFalse(chain.called, "aucun outil exécuté");

        String token = eactes.token();
        MockHttpServletRequest noProof = post();
        noProof.addHeader("Authorization", "DPoP " + token);
        assertEquals(401, serve(noProof).getStatus());

        MockHttpServletRequest noToken = post();
        noToken.addHeader("DPoP", eactes.proof(token));
        assertEquals(401, serve(noToken).getStatus());
    }

    @Test
    void refusesBearerAndNeverRepeatsTheToken() throws Exception {
        String token = eactes.token();
        MockHttpServletRequest request = post();
        request.addHeader("Authorization", "Bearer " + token);
        request.addHeader("DPoP", eactes.proof(token));

        MockHttpServletResponse response = serve(request);

        assertEquals(401, response.getStatus());
        assertFalse(response.getContentAsString().contains(token), "le jeton ne revient jamais au client");
        assertFalse(response.getHeader("WWW-Authenticate").contains(token));

        // schéma refusé ou preuve absente : réponse identique, le motif du refus ne fuit pas
        MockHttpServletRequest schemeOnly = post();
        schemeOnly.addHeader("Authorization", "Bearer " + token);
        assertEquals(response.getContentAsString(), serve(schemeOnly).getContentAsString());
    }

    @Test
    void refusesSeveralProofsAndAProofForAnotherUrl() throws Exception {
        String token = eactes.token();
        MockHttpServletRequest twice = post();
        twice.addHeader("Authorization", "DPoP " + token);
        twice.addHeader("DPoP", eactes.proof(token));
        twice.addHeader("DPoP", eactes.proof(token));
        assertEquals(401, serve(twice).getStatus());

        // la preuve nomme l'URL interne du conteneur, pas celle que le client a vue
        MockHttpServletRequest internal = post();
        internal.addHeader("Authorization", "DPoP " + token);
        internal.addHeader("DPoP", eactes.proof("POST", "http://legi-api:8080/mcp", token, b -> b));
        assertEquals(401, serve(internal).getStatus());
        assertFalse(chain.called);
    }

    @Test
    void forbidsWhenTheTokenGrantsNothingHere() throws Exception {
        String token = eactes.token(b -> b.claim("roles", List.of("USER")));
        MockHttpServletRequest request = post();
        request.addHeader("Authorization", "DPoP " + token);
        request.addHeader("DPoP", eactes.proof(token));

        MockHttpServletResponse response = serve(request);

        assertEquals(403, response.getStatus());
        assertFalse(chain.called);
        assertEquals("DPoP error=\"insufficient_scope\", scope=\"mcp:tools\", algs=\"ES256\"",
                response.getHeader("WWW-Authenticate"));
        assertTrue(response.getContentAsString().startsWith("{\"error\":\"insufficient_scope\""));
    }

    @Test
    void leavesGetAndOptionsAndDeletePublic() throws Exception {
        MockHttpServletRequest card = new MockHttpServletRequest("GET", "/mcp");
        card.setScheme("https");
        card.setServerName("mcp.e-actes.app");
        serve(card);
        serve(new MockHttpServletRequest("OPTIONS", "/mcp"));
        serve(new MockHttpServletRequest("DELETE", "/mcp"));

        assertTrue(chain.called, "la carte de visite et le prévol CORS passent sans jeton");
        assertEquals(0, jwks.hits(), "aucune vérification n'est tentée sur ces méthodes");
    }

    @Test
    void externalUrlIsWhatTheClientNamedWithoutQueryNorDefaultPort() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setScheme("https");
        request.setServerName("mcp.e-actes.app");
        request.setServerPort(443);
        request.setQueryString("id=1");
        assertEquals("https://mcp.e-actes.app/mcp", McpAuthFilter.externalUrl(request));

        request.setServerPort(8443);
        assertEquals("https://mcp.e-actes.app:8443/mcp", McpAuthFilter.externalUrl(request));

        MockHttpServletRequest local = new MockHttpServletRequest("POST", "/mcp");
        local.setServerPort(8080);
        assertEquals("http://localhost:8080/mcp", McpAuthFilter.externalUrl(local));
    }
}
