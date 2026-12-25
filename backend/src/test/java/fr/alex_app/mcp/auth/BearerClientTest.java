package fr.alex_app.mcp.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Les assistants MCP (client {@code alex-assistant} : Claude Code, lancé par Claudian) : jetons Bearer, sans {@code cnf} ni preuve (alex-app.fr DESIGN.md §1,
 * « Claude Code »). Seuls les clients de {@code alex.alex_mcp.auth.bearer-client-ids} y ont droit ; un jeton lié à une clé
 * n'est jamais accepté en Bearer, et un jeton sans clé jamais en DPoP.
 */
class BearerClientTest {

    private final TestClock clock = new TestClock();
    private final Alex alex = new Alex(clock);
    private final FakeJwks jwks = new FakeJwks().publish(alex.idpKey().toPublicJWK());
    private final DpopAuthorizer withAssistant = new DpopAuthorizer(alex.keys(jwks, clock),
            new DpopProofs(clock), withBearer(List.of("alex-assistant")), clock);
    private final DpopAuthorizer dpopOnly = new DpopAuthorizer(alex.keys(jwks, clock),
            new DpopProofs(clock), withBearer(List.of()), clock);

    @AfterEach
    void stopIssuer() {
        jwks.close();
    }

    private DpopAuthorizer.Config withBearer(List<String> clients) {
        DpopAuthorizer.Config c = alex.config();
        return new DpopAuthorizer.Config(c.issuer(), c.resource(), c.clientId(), c.scope(), c.roles(), clients);
    }

    /** Un jeton d'assistant MCP, tel que l'API l'émet : client alex-assistant, pas de cnf. */
    private String assistantToken() throws Exception {
        return alex.token(b -> b.claim("client_id", "alex-assistant").claim("cnf", null));
    }

    private AuthPrincipal bearer(DpopAuthorizer authorizer, String token) {
        return authorizer.authenticate("Bearer " + token, List.of(), "POST", Alex.MCP_URL);
    }

    @Test
    void acceptsAnAssistantBearerToken() throws Exception {
        AuthPrincipal principal = bearer(withAssistant, assistantToken());
        assertEquals(Alex.USER, principal.subject());
        assertEquals(Alex.DEVICE, principal.device());
    }

    @Test
    void neverAcceptsAKeyBoundTokenOrAnotherClientAsBearer() throws Exception {
        String desktop = alex.token();
        Alex.assertDenied(401, () -> bearer(withAssistant, desktop));
        String assistantWithKey = alex.token(b -> b.claim("client_id", "alex-assistant"));
        Alex.assertDenied(401, () -> bearer(withAssistant, assistantWithKey));
        String desktopWithoutKey = alex.token(b -> b.claim("cnf", null));
        Alex.assertDenied(401, () -> bearer(withAssistant, desktopWithoutKey));
    }

    @Test
    void anAssistantTokenIsNotADpopTokenAndBearerCanBeTurnedOff() throws Exception {
        String token = assistantToken();
        Alex.assertDenied(401, () -> withAssistant.authenticate("DPoP " + token, List.of(alex.proof(token)),
                "POST", Alex.MCP_URL));
        Alex.assertDenied(401, () -> bearer(dpopOnly, token));
    }

    @Test
    void theScopeAndRolesStillApply() throws Exception {
        String noScope = alex.token(b -> b.claim("client_id", "alex-assistant").claim("cnf", null).claim("scope", ""));
        Alex.assertDenied(403, () -> bearer(withAssistant, noScope));
        String noRole = alex.token(b -> b.claim("client_id", "alex-assistant").claim("cnf", null)
                .claim("roles", List.of("USER")));
        Alex.assertDenied(403, () -> bearer(withAssistant, noRole));
    }
}
