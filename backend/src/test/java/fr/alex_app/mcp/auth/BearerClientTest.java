package fr.alex_app.mcp.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Les assistants MCP (client {@code eactes-assistant} : Claude Code, lancé par Claudian) : jetons Bearer, sans {@code cnf} ni preuve (e-actes.app DESIGN.md §1,
 * « Claude Code »). Seuls les clients de {@code alex.alex_mcp.auth.bearer-client-ids} y ont droit ; un jeton lié à une clé
 * n'est jamais accepté en Bearer, et un jeton sans clé jamais en DPoP.
 */
class BearerClientTest {

    private final TestClock clock = new TestClock();
    private final Eactes eactes = new Eactes(clock);
    private final FakeJwks jwks = new FakeJwks().publish(eactes.idpKey().toPublicJWK());
    private final DpopAuthorizer withAssistant = new DpopAuthorizer(eactes.keys(jwks, clock),
            new DpopProofs(clock), withBearer(List.of("eactes-assistant")), clock);
    private final DpopAuthorizer dpopOnly = new DpopAuthorizer(eactes.keys(jwks, clock),
            new DpopProofs(clock), withBearer(List.of()), clock);

    @AfterEach
    void stopIssuer() {
        jwks.close();
    }

    private DpopAuthorizer.Config withBearer(List<String> clients) {
        DpopAuthorizer.Config c = eactes.config();
        return new DpopAuthorizer.Config(c.issuer(), c.resource(), c.clientId(), c.scope(), c.roles(), clients);
    }

    /** Un jeton d'assistant MCP, tel que l'API l'émet : client eactes-assistant, pas de cnf. */
    private String assistantToken() throws Exception {
        return eactes.token(b -> b.claim("client_id", "eactes-assistant").claim("cnf", null));
    }

    private AuthPrincipal bearer(DpopAuthorizer authorizer, String token) {
        return authorizer.authenticate("Bearer " + token, List.of(), "POST", Eactes.MCP_URL);
    }

    @Test
    void acceptsAnAssistantBearerToken() throws Exception {
        AuthPrincipal principal = bearer(withAssistant, assistantToken());
        assertEquals(Eactes.USER, principal.subject());
        assertEquals(Eactes.DEVICE, principal.device());
    }

    @Test
    void neverAcceptsAKeyBoundTokenOrAnotherClientAsBearer() throws Exception {
        String desktop = eactes.token();
        Eactes.assertDenied(401, () -> bearer(withAssistant, desktop));
        String assistantWithKey = eactes.token(b -> b.claim("client_id", "eactes-assistant"));
        Eactes.assertDenied(401, () -> bearer(withAssistant, assistantWithKey));
        String desktopWithoutKey = eactes.token(b -> b.claim("cnf", null));
        Eactes.assertDenied(401, () -> bearer(withAssistant, desktopWithoutKey));
    }

    @Test
    void anAssistantTokenIsNotADpopTokenAndBearerCanBeTurnedOff() throws Exception {
        String token = assistantToken();
        Eactes.assertDenied(401, () -> withAssistant.authenticate("DPoP " + token, List.of(eactes.proof(token)),
                "POST", Eactes.MCP_URL));
        Eactes.assertDenied(401, () -> bearer(dpopOnly, token));
    }

    @Test
    void theScopeAndRolesStillApply() throws Exception {
        String noScope = eactes.token(b -> b.claim("client_id", "eactes-assistant").claim("cnf", null).claim("scope", ""));
        Eactes.assertDenied(403, () -> bearer(withAssistant, noScope));
        String noRole = eactes.token(b -> b.claim("client_id", "eactes-assistant").claim("cnf", null)
                .claim("roles", List.of("USER")));
        Eactes.assertDenied(403, () -> bearer(withAssistant, noRole));
    }
}
