package fr.alex_app.mcp;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import fr.alex_app.mcp.bodacc.BodaccClient;
import fr.alex_app.mcp.consult.ArticleService;
import fr.alex_app.mcp.consult.ArticleLinkService;
import fr.alex_app.mcp.consult.SectionService;
import fr.alex_app.mcp.consult.TextService;
import fr.alex_app.mcp.api.NotImplementedException;
import fr.alex_app.mcp.mcp.BodaccTools;
import fr.alex_app.mcp.mcp.JudilibreTools;
import fr.alex_app.mcp.mcp.JudilibreUpstream;
import fr.alex_app.mcp.mcp.LegifranceTools;
import fr.alex_app.mcp.mcp.SectionIndex;
import fr.alex_app.mcp.search.SearchService;
import org.springframework.context.annotation.Import;

/**
 * Web layer only: no Postgres or Elasticsearch needed. The JUDILIBRE proxy talks to a fake PISTE (OAuth +
 * upstream) on a loopback port; its tests are ordered (the shared proxy caches its token across them).
 */
@WebMvcTest
// the MCP server is a controller of this slice: its tool beans need the (mocked) JUDILIBRE upstream
@Import({LegifranceTools.class, JudilibreTools.class, BodaccTools.class})
@TestMethodOrder(OrderAnnotation.class)
class McpApplicationTests {

    @Autowired
    MockMvc mvc;

    static final FakePiste PISTE = new FakePiste();

    @DynamicPropertySource
    static void judilibreUpstream(DynamicPropertyRegistry registry) {
        registry.add("alex.alex_mcp.judilibre.url", PISTE::url);
        registry.add("alex.alex_mcp.piste.oauth-url", PISTE::oauthUrl);
        registry.add("alex.alex_mcp.judilibre.client-id", () -> "fake-id");
        registry.add("alex.alex_mcp.judilibre.client-secret", () -> "fake-secret");
    }

    @BeforeEach
    void resetFakePiste() {
        PISTE.reset();
    }

    @AfterAll
    static void stopFakePiste() {
        PISTE.close();
    }

    @MockitoBean
    BodaccClient bodacc;

    @MockitoBean
    ArticleService articles;   // data access is covered against the real API by tools/piste/compare.py

    @MockitoBean
    SectionService sections;

    @MockitoBean
    ArticleLinkService links;

    @MockitoBean
    TextService texts;

    @MockitoBean
    JudilibreUpstream mcpUpstream;

    @MockitoBean
    fr.alex_app.mcp.judilibre.JudilibreStatus judilibreStatus;

    @MockitoBean
    SectionIndex mcpSectionIndex;

    @MockitoBean
    SearchService search;

    @MockitoBean
    fr.alex_app.mcp.stats.StatsService stats;   // GET /stats : service simulé dans cette tranche web

    @Test
    void rootAnswers() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(jsonPath("$.service").value("mcp-api"));
    }

    @Test
    void contractOperationsAnswer501UntilImplemented() throws Exception {
        mvc.perform(post("/legifrance/consult/jorf").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer piste-token-ignored")
                        .content("{\"textCid\":\"JORFTEXT000000886460\"}"))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.error").value("NOT_IMPLEMENTED"))
                .andExpect(jsonPath("$.operation").value("POST /legifrance/consult/jorf"));
        mvc.perform(get("/legifrance/misc/commitId")).andExpect(status().isNotImplemented());
    }

    @Test
    void searchAnswersOnServedFundsAnd501OnTheOthers() throws Exception {
        String body = "{\"fond\":\"%s\",\"recherche\":{\"champs\":[{\"typeChamp\":\"ALL\","
                + "\"criteres\":[{\"valeur\":\"divorce\",\"operateur\":\"ET\",\"typeRecherche\":\"UN_DES_MOTS\"}]}],"
                + "\"pageNumber\":1,\"pageSize\":10}}";
        when(search.search(argThat(r -> r != null && "JURI".equals(r.path("fond").asString()))))
                .thenThrow(new NotImplementedException("POST /legifrance/search (fond JURI)"));
        // the mocked service answers null here: the controller wraps it (field parity is compare.py's job)
        mvc.perform(post("/legifrance/search").contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted("CODE_ETAT")))
                .andExpect(status().isOk());
        mvc.perform(post("/legifrance/search").contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted("JURI")))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.error").value("NOT_IMPLEMENTED"));
        // the other Search Controller operations keep the generated 501
        mvc.perform(post("/legifrance/search/nearestVersion").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotImplemented());
    }

    @Test
    void implementedSectionAndLinkEndpointsAnswer() throws Exception {
        // mocked services answer null bodies here; the field-level parity is compare.py's job
        for (String path : new String[] { "/legifrance/consult/getSectionByCid",
                "/legifrance/consult/relatedLinksArticle", "/legifrance/consult/concordanceLinksArticle",
                "/legifrance/consult/sameNumArticle" }) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void unresolvableTextRequestsAnswerPistes400() throws Exception {
        // the mocked TextService resolves nothing (null): the controllers must answer PISTE's 400
        for (String path : new String[] { "/legifrance/consult/legiPart", "/legifrance/consult/lawDecree",
                "/legifrance/consult/code", "/legifrance/consult/code/tableMatieres",
                "/legifrance/consult/legi/tableMatieres", "/legifrance/consult/getCodeWithAncienId" }) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value("Bad Request"));
        }
    }

    @Test
    void servesTheLegifranceContractForThisHost() throws Exception {
        mvc.perform(get("/legifrance-v2.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.swagger").value("2.0"))
                .andExpect(jsonPath("$.info.version").value("2.4.2"))
                .andExpect(jsonPath("$.host").value("api.mcp.alex-app.fr"))
                .andExpect(jsonPath("$.basePath").value("/"))
                .andExpect(jsonPath("$.securityDefinitions").doesNotExist())
                .andExpect(jsonPath("$.paths['/legifrance/consult/getArticle'].post").exists());
    }

    @Test
    @Order(1)
    void judilibreEndpointsAreProxiedWithTheCachedPisteBearer() throws Exception {
        PISTE.route("/healthcheck", FakePiste.Response.json(200, "{\"status\":\"disponible\"}"));
        PISTE.route("/search", FakePiste.Response.json(200, "{\"total\":2025}"));

        mvc.perform(get("/judilibre/healthcheck").header("Authorization", "Bearer client-junk"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("disponible"));
        // the query in the URL (not .param(): the proxy forwards the raw query string)
        mvc.perform(get("/judilibre/search?query=brevet"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2025));

        // the token: PISTE's client_credentials flow, fetched once then cached for both calls
        assertEquals(1, PISTE.tokenRequests());
        FakePiste.Request token = PISTE.requests().get(0);
        assertTrue(token.bodyText().contains("grant_type=client_credentials"), token.bodyText());
        assertTrue(token.bodyText().contains("client_id=fake-id"), token.bodyText());
        assertTrue(token.bodyText().contains("scope=openid"), token.bodyText());

        // forwarded: our Bearer replaced the client's credential, the raw query kept
        List<FakePiste.Request> forwarded = PISTE.requests().stream()
                .filter(r -> !r.path().equals("/api/oauth/token")).toList();
        assertEquals(2, forwarded.size());
        assertEquals("Bearer fake-token", forwarded.get(0).header("Authorization"));
        assertEquals("Bearer fake-token", forwarded.get(1).header("Authorization"));
        assertEquals("query=brevet", forwarded.get(1).query());
    }

    @Test
    @Order(2)
    void judilibreProxyPassesUpstreamAnswersAndFailuresThrough() throws Exception {
        PISTE.route("/taxonomy", FakePiste.Response.json(404, "{\"error\":\"Not Found\"}"));
        mvc.perform(get("/judilibre/taxonomy"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Not Found"));

        PISTE.dead("/scan");                       // the connection closes without an answer
        mvc.perform(get("/judilibre/scan"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error").value("BAD_GATEWAY"))
                .andExpect(jsonPath("$.operation").value("GET /judilibre/scan"));

        // without the prefix, the JUDILIBRE paths do not exist (the same convention as /legifrance)
        mvc.perform(get("/healthcheck")).andExpect(status().isNotFound());
    }

    @Test
    @Order(3)
    void judilibreProxyRetriesOnceWithAFreshTokenOn401() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        PISTE.route("/stats", r -> hits.getAndIncrement() == 0
                ? FakePiste.Response.json(401, "{\"error\":\"Unauthorized\"}")
                : FakePiste.Response.json(200, "{\"ok\":true}"));
        mvc.perform(get("/judilibre/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
        assertEquals(2, hits.get());
        assertEquals(1, PISTE.tokenRequests());    // the cached token was invalidated and refetched once
    }

    @Test
    void servesTheJudilibreContractForThisHost() throws Exception {
        mvc.perform(get("/judilibre.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").value("3.0.2"))
                .andExpect(jsonPath("$.info.version").value("1.2.5"))
                .andExpect(jsonPath("$.tags[0].name").value("judilibre"))
                .andExpect(jsonPath("$.components.securitySchemes").doesNotExist())
                .andExpect(jsonPath("$.paths['/judilibre/search'].get.tags[0]").value("judilibre"))
                .andExpect(jsonPath("$.paths['/judilibre/search'].get.security").doesNotExist());
    }
}
