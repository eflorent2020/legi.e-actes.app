package fr.alex_app.mcp.auth;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import fr.alex_app.mcp.bodacc.BodaccClient;
import fr.alex_app.mcp.consult.ArticleLinkService;
import fr.alex_app.mcp.consult.ArticleService;
import fr.alex_app.mcp.consult.SectionService;
import fr.alex_app.mcp.consult.TextService;
import fr.alex_app.mcp.mcp.BodaccTools;
import fr.alex_app.mcp.mcp.JudilibreTools;
import fr.alex_app.mcp.mcp.JudilibreUpstream;
import fr.alex_app.mcp.mcp.LegifranceTools;
import fr.alex_app.mcp.mcp.McpServer;
import fr.alex_app.mcp.mcp.SectionIndex;
import fr.alex_app.mcp.search.SearchService;

/**
 * Le branchement réel ({@link McpAuthConfig}) sur le serveur MCP : {@code POST /mcp} est gardé par le filtre,
 * {@code GET /mcp} reste la carte publique, le prévol CORS passe, et aucune autre route n'est touchée. Jetons et
 * preuves sont signés pour de vrai, sur la clé que l'émetteur simulé publie au {@code kid} du jeton.
 */
@WebMvcTest(McpServer.class)
@Import({LegifranceTools.class, JudilibreTools.class, BodaccTools.class, McpAuthConfig.class})
class McpAuthWebTest {

    private static final FakeJwks JWKS = new FakeJwks();
    private static final Alex ALEX = new Alex(Clock.systemUTC());
    private static final String INITIALIZE = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\","
            + "\"params\":{\"protocolVersion\":\"2025-06-18\"}}";

    static {
        JWKS.publish(ALEX.idpKey().toPublicJWK());
    }

    @DynamicPropertySource
    static void issuer(DynamicPropertyRegistry registry) {
        registry.add("alex.alex_mcp.auth.jwks-url", JWKS::url);
        registry.add("alex.alex_mcp.auth.protect", () -> "/mcp,/judilibre-copie/*");
        registry.add("alex.alex_mcp.cors-origins", () -> "https://mcp.alex-app.fr");
    }

    /** La requête vue de l'extérieur (l'edge Caddy) : c'est l'URL que les preuves DPoP nomment en {@code htu}. */
    private static RequestPostProcessor external() {
        return request -> {
            request.setScheme("https");
            request.setServerName("mcp.alex-app.fr");
            request.setServerPort(443);
            return request;
        };
    }

    @AfterAll
    static void stopIssuer() {
        JWKS.close();
    }

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ArticleService articles;

    @MockitoBean
    SectionService sections;

    @MockitoBean
    ArticleLinkService links;

    @MockitoBean
    TextService texts;

    @MockitoBean
    SectionIndex sectionIndex;

    @MockitoBean
    SearchService search;

    @MockitoBean
    JudilibreUpstream upstream;

    @MockitoBean
    BodaccClient bodacc;

    /** Les deux en-têtes que le desktop met sur chaque appel d'un service. */
    private MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) throws Exception {
        String token = ALEX.token();
        return request.with(external()).header("Authorization", "DPoP " + token).header("DPoP", ALEX.proof(token));
    }

    @Test
    void judilibreCopyStatusNeedsATokenEvenOnGet() throws Exception {
        mvc.perform(get("/judilibre-copie/status").with(external()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_token"));
        // le prévol CORS reste libre
        mvc.perform(options("/judilibre-copie/status").header("Origin", "https://mcp.alex-app.fr")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().is(org.hamcrest.Matchers.not(401)));
    }

    @Test
    void postWithoutCredentialsIsChallenged() throws Exception {
        mvc.perform(post("/mcp").with(external()).contentType(MediaType.APPLICATION_JSON).content(INITIALIZE))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "DPoP error=\"invalid_token\", algs=\"ES256\""))
                .andExpect(jsonPath("$.error").value("invalid_token"));
    }

    @Test
    void postWithTokenAndProofSpeaksTheProtocol() throws Exception {
        mvc.perform(authorized(post("/mcp").contentType(MediaType.APPLICATION_JSON).content(INITIALIZE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.protocolVersion").value("2025-06-18"))
                .andExpect(jsonPath("$.result.serverInfo.name").value("mcp-alex-app"));
    }

    @Test
    void toolsListNeedsTheSameCredentials() throws Exception {
        String list = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}";
        mvc.perform(post("/mcp").with(external()).contentType(MediaType.APPLICATION_JSON).content(list))
                .andExpect(status().isUnauthorized());
        mvc.perform(authorized(post("/mcp").contentType(MediaType.APPLICATION_JSON).content(list)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.tools[0].name").exists());
    }

    @Test
    void aTokenGrantingNothingHereAnswersInsufficientScope() throws Exception {
        String token = ALEX.token(b -> b.claim("roles", List.of("USER")));
        mvc.perform(post("/mcp").with(external()).contentType(MediaType.APPLICATION_JSON).content(INITIALIZE)
                        .header("Authorization", "DPoP " + token).header("DPoP", ALEX.proof(token)))
                .andExpect(status().isForbidden())
                .andExpect(header().string("WWW-Authenticate",
                        "DPoP error=\"insufficient_scope\", scope=\"mcp:tools\", algs=\"ES256\""))
                .andExpect(jsonPath("$.error").value("insufficient_scope"));
    }

    @Test
    void cardStaysPublic() throws Exception {
        mvc.perform(get("/mcp"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.auth").value(containsString("DPoP")));
    }

    @Test
    void corsPreflightPassesWithoutCredentials() throws Exception {
        mvc.perform(options("/mcp").header("Origin", "https://mcp.alex-app.fr")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,dpop,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("POST")))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("dpop")));
    }

    @Test
    void routesOutsideTheProtectedPathsAreUntouched() throws Exception {
        // hors de alex.alex_mcp.auth.protect : pas de 401 (404 ici, la tranche ne charge pas les contrôleurs REST)
        mvc.perform(post("/legifrance/consult/getArticle").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void statsRouteIsPublic() throws Exception {
        // /stats n'est pas dans protect : le filtre ne le challenge pas (404 ici, StatsController non chargé).
        mvc.perform(get("/stats").with(external()))
                .andExpect(status().isNotFound());
    }
}
