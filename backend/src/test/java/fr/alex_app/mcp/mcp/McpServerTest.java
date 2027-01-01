package fr.alex_app.mcp.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import fr.alex_app.mcp.consult.ArticleLinkService;
import fr.alex_app.mcp.consult.ArticleService;
import fr.alex_app.mcp.consult.SectionService;
import fr.alex_app.mcp.consult.TextService;
import fr.alex_app.mcp.search.SearchService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Le serveur MCP dans la tranche web : protocole JSON-RPC (initialize, ping, tools/list, tools/call,
 * lots, notifications), exécution des outils sur les services simulés (Légifrance) et sur l'amont
 * simulé (Judilibre), carte de visite du GET /mcp. L'autorisation (jeton Alex + preuve DPoP) est un
 * filtre en amont, testé à part (fr.alex_app.mcp.auth) : cette tranche parle protocole, sans lui.
 */
@WebMvcTest(McpServer.class)
@Import({LegifranceTools.class, JudilibreTools.class, BodaccTools.class})
class McpServerTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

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
    fr.alex_app.mcp.bodacc.BodaccClient bodacc;

    // ------------------------------------------------------------------ transport

    private JsonNode rpc(String body) throws Exception {
        return mapper.readTree(mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String toolText(JsonNode response) {
        assertTrue(response.path("result").path("isError").asBoolean(false), "outil en erreur : " + response);
        return response.path("result").path("content").get(0).path("text").asString();
    }

    private String okToolText(JsonNode response) {
        assertTrue(!response.path("result").path("isError").asBoolean(false), "erreur inattendue : " + response);
        return response.path("result").path("content").get(0).path("text").asString();
    }

    private JsonNode callTool(String name, String argsJson) throws Exception {
        return rpc("{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"tools/call\",\"params\":{\"name\":\"" + name
                + "\",\"arguments\":" + argsJson + "}}");
    }

    @Test
    void initializeNegocieLaVersionEtDonneLesInstructions() throws Exception {
        JsonNode r = rpc("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-03-26\"}}");
        assertEquals("2025-03-26", r.path("result").path("protocolVersion").asString());
        assertEquals("mcp-alex-app", r.path("result").path("serverInfo").path("name").asString());
        assertTrue(r.path("result").path("capabilities").path("tools").isObject());
        assertTrue(r.path("result").path("instructions").asString().contains("Légifrance"));
        JsonNode old = rpc("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"1999-01-01\"}}");
        assertEquals("2025-06-18", old.path("result").path("protocolVersion").asString());
    }

    @Test
    void pingNotificationsLotsEtMethodeInconnue() throws Exception {
        assertEquals("{}", rpc("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"ping\"}").path("result").toString());
        mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"))
                .andExpect(status().isAccepted());
        assertEquals(-32601, rpc("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"resources/list\"}").path("error").path("code").asInt());
        // lot : seule la notification n'a pas de réponse
        JsonNode batch = rpc("[{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"ping\"},"
                + "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\"}]");
        assertTrue(batch.isArray() && batch.size() == 1 && batch.get(0).path("id").asInt() == 5, batch.toString());
        mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON).content("{pas du json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value(-32700));
    }

    @Test
    void toolsListExposeLesTreizeOutils() throws Exception {
        JsonNode tools = rpc("{\"jsonrpc\":\"2.0\",\"id\":6,\"method\":\"tools/list\"}").path("result").path("tools");
        assertEquals(13, tools.size());
        for (String name : new String[] {"legifrance_rechercher", "legifrance_consulter", "judilibre_rechercher",
                "judilibre_citant_article", "jurisprudence_question", "judilibre_decision", "judilibre_taxonomie",
                "bodacc_annonce", "bodacc_retablissement_personnel", "bodacc_rechercher", "bodacc_entreprise",
                "bodacc_procedures_collectives", "bodacc_referentiel"}) {
            assertTrue(find(tools, name) != null, name + " manquant");
        }
        JsonNode search = find(tools, "judilibre_rechercher");
        assertTrue(search.path("inputSchema").path("required").toString().contains("recherche"));
        assertTrue(search.path("inputSchema").path("properties").path("tri").path("enum").toString().contains("scorepub"));
        JsonNode lf = find(tools, "legifrance_rechercher");
        assertTrue(lf.path("inputSchema").path("properties").path("fond").path("enum").toString().contains("CODE_ETAT"));
    }

    // ------------------------------------------------------------------ Légifrance (services simulés)

    @Test
    void legifranceConsulterSertLeServiceArticle() throws Exception {
        when(articles.getArticle("LEGIARTI000032041571")).thenReturn((tools.jackson.databind.node.ObjectNode) mapper.readTree("""
                {"executionTime":0,"article":{"id":"LEGIARTI000032041571","num":"1240","etat":"VIGUEUR",
                 "dateDebut":1475280000000,"dateFin":32503651200000,
                 "textTitles":[{"titre":"Code civil"}],
                 "texteHtml":"<p>Tout fait quelconque de l'homme…</p>"}}"""));
        String txt = okToolText(callTool("legifrance_consulter", "{\"id\":\"LEGIARTI000032041571\"}"));
        assertTrue(txt.startsWith("Article 1240 — Code civil — VIGUEUR — en vigueur du 2016-10-01\n"
                + "id : LEGIARTI000032041571\n\nTout fait quelconque de l'homme…"), txt);
    }

    @Test
    void legifranceConsulterSertLeServiceTexte() throws Exception {
        when(texts.legiPart(eq("LEGITEXT000006070721"), any())).thenReturn((tools.jackson.databind.node.ObjectNode) mapper.readTree("""
                {"id":"LEGITEXT000006070721","title":"Code civil",
                 "articles":[{"num":"preliminaire","id":"LEGIARTI0"}]}"""));
        String txt = okToolText(callTool("legifrance_consulter", "{\"id\":\"LEGITEXT000006070721\",\"date\":\"2026-01-01\"}"));
        assertTrue(txt.startsWith("Code civil\nid : LEGITEXT000006070721"), txt);
        assertTrue(txt.contains("Article preliminaire — LEGIARTI0"));
        verify(texts).legiPart("LEGITEXT000006070721", "2026-01-01");
    }

    @Test
    void legifranceConsulterResoutUneSection() throws Exception {
        when(sectionIndex.parentTexteCid("LEGISCTA000006176441")).thenReturn(List.of("LEGITEXT000006074220"));
        when(texts.code(eq("LEGITEXT000006074220"), any(), eq("LEGISCTA000006176441"))).thenReturn(
                (tools.jackson.databind.node.ObjectNode) mapper.readTree("""
                        {"id":"LEGITEXT000006074220_2026-01-01","cid":"LEGITEXT000006074220",
                         "title":"Code de l'environnement","nature":"CODE",
                         "sections":[{"id":"LEGISCTA000006176441","title":"Livre Ier","sectionConsultee":true,
                                      "articles":[{"num":"L121-8","id":"LEGIARTI000006832870","content":"La commission…"}]}]}"""));
        String txt = okToolText(callTool("legifrance_consulter", "{\"id\":\"LEGISCTA000006176441\"}"));
        assertTrue(txt.contains("## Livre Ier"), txt);
        assertTrue(txt.contains("Article L121-8 — LEGIARTI000006832870"), txt);
        verify(texts).code(eq("LEGITEXT000006074220"), any(), eq("LEGISCTA000006176441"));
    }

    @Test
    void legifranceErreursLisibles() throws Exception {
        // article inconnu du service
        when(articles.getArticle("LEGIARTI999999999999")).thenReturn((tools.jackson.databind.node.ObjectNode) mapper.readTree("{\"article\":null}"));
        assertTrue(toolText(callTool("legifrance_consulter", "{\"id\":\"LEGIARTI999999999999\"}"))
                .contains("article introuvable"));
        // identifiant mal formé : erreur de paramètre, pas d'appel amont
        assertTrue(toolText(callTool("legifrance_consulter", "{\"id\":\"oui oui\"}"))
                .contains("Identifiant Légifrance invalide"));
        // type non servi : 501 lisible
        assertTrue(toolText(callTool("legifrance_consulter", "{\"id\":\"JORFTEXT000000886460\"}"))
                .contains("501"));
        // recherche : un fonds sans données ici (JURI) reste un 501 lisible, avec l'alternative
        String txt = toolText(callTool("legifrance_rechercher", "{\"recherche\":\"x\",\"fond\":\"JURI\"}"));
        assertTrue(txt.contains("n'est pas servi"), txt);
        assertTrue(txt.contains("judilibre_rechercher"), txt);
    }

    @Test
    void legifranceRechercherSertLeServiceSearch() throws Exception {
        when(search.search(any())).thenReturn((tools.jackson.databind.node.ObjectNode) mapper.readTree("""
                {"totalResultNumber":12,"typePagination":"DEFAUT","results":[
                  {"titles":[{"id":"LEGISCTA1","cid":"LEGISCTA1","title":"Code civil"},
                             {"id":"LEGITEXT1_01-01-2018","cid":"LEGITEXT1","title":"Code civil",
                              "legalStatus":"VIGUEUR","nature":"CODE"}],
                   "type":"data_text_arti","nature":"CODE","origin":"LEGI","etat":"VIGUEUR",
                   "moreArticle":true,"moreArticlesCount":4,
                   "sections":[{"id":"LEGISCTA1","title":"Chapitre Ier","extracts":[
                     {"id":"LEGIARTI000032041571","num":"1240","legalStatus":"VIGUEUR",
                      "values":["[...]un <mark>dommage</mark> certain[...]"],"type":"articles"}]}]}]}"""));
        String txt = okToolText(callTool("legifrance_rechercher",
                "{\"recherche\":\"dommage\",\"fond\":\"CODE_ETAT\",\"code\":\"Code civil\",\"taille\":5}"));
        assertTrue(txt.contains("12 texte(s) Légifrance (page 1)."), txt);
        assertTrue(txt.contains("1. Code civil — CODE — VIGUEUR"), txt);
        assertTrue(txt.contains("Article 1240 — LEGIARTI000032041571"), txt);
        assertTrue(txt.contains("**dommage**"), txt);
        assertTrue(txt.contains("4 autre(s) article(s)"), txt);
        assertTrue(txt.contains("Page suivante : page=2."), txt);
        ArgumentCaptor<tools.jackson.databind.node.ObjectNode> req =
                ArgumentCaptor.forClass(tools.jackson.databind.node.ObjectNode.class);
        verify(search).search(req.capture());
        assertEquals("CODE_ETAT", req.getValue().path("fond").asString());
        assertEquals("dommage", req.getValue().path("recherche").path("champs").get(0)
                .path("criteres").get(0).path("valeur").asString());
        assertEquals("Code civil", req.getValue().path("recherche").path("filtres").get(0)
                .path("valeurs").get(0).asString());
        assertEquals(5, req.getValue().path("recherche").path("pageSize").asInt());
    }

    // ------------------------------------------------------------------ Judilibre (amont simulé)

    @Test
    void judilibreRechercherFormateLaReponseAmont() throws Exception {
        JsonNode search;
        try (var in = getClass().getResourceAsStream("/judilibre/judilibre-search.json")) {
            search = mapper.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        when(upstream.get(eq("/search"), anyMap())).thenReturn(search);
        String txt = okToolText(callTool("judilibre_rechercher", "{\"recherche\":\"faute inexcusable\",\"chambre\":\"civ2\"}"));
        assertTrue(txt.contains("décision(s) Judilibre"), txt);
        assertTrue(txt.contains("**"), "surlignage");
        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<Map<String, ?>> q = (ArgumentCaptor) ArgumentCaptor.forClass(Map.class);
        verify(upstream).get(eq("/search"), q.capture());
        assertEquals("faute inexcusable", q.getValue().get("query"));
        assertEquals(List.of("cc"), q.getValue().get("jurisdiction"));
        assertEquals(List.of("civ2"), q.getValue().get("chamber"));
        assertEquals("scorepub", q.getValue().get("sort"));
    }

    @Test
    void judilibreErreurAmontRendueLisible() throws Exception {
        when(upstream.get(eq("/taxonomy"), anyMap()))
                .thenThrow(new JudilibreUpstream.UpstreamException(
                        "Judilibre : quota de l'API JUDILIBRE dépassé (429). Ne pas réessayer avant."));
        assertTrue(toolText(callTool("judilibre_taxonomie", "{\"id\":\"chamber\"}")).contains("429"));
    }

    @Test
    void judilibreDecisionValideSonIdentifiant() throws Exception {
        assertTrue(toolText(callTool("judilibre_decision", "{\"id\":\"pas-hex\"}"))
                .contains("Identifiant Judilibre invalide"));
    }

    @Test
    void outilInconnuRepondInvalidParams() throws Exception {
        assertEquals(-32602, callTool("inexistant", "{}").path("error").path("code").asInt());
    }

    // ------------------------------------------------------------------ carte de visite

    @Test
    void getMcpRepondLaCarte405() throws Exception {
        String body = mvc.perform(get("/mcp"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "POST"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode card = mapper.readTree(body);
        assertEquals("mcp-alex-app", card.path("service").asString());
        assertEquals("POST /mcp", card.path("endpoint").asString());
        assertEquals(13, card.path("tools").size());
        assertTrue(card.path("auth").asString().contains("DPoP"));
    }

    private static JsonNode find(JsonNode tools, String name) {
        for (JsonNode t : tools) {
            if (name.equals(t.path("name").asString())) {
                return t;
            }
        }
        return null;
    }
}
