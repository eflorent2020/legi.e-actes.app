package fr.alex_app.mcp.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Fonctions pures du serveur MCP : texte (stripHtml, chunk, dates), paramètres (schéma + contrôle),
 * mise en forme Légifrance et Judilibre — port des tests du plugin Obsidian Alex (test/mcp.test.ts),
 * avec les réponses RÉELLES de Judilibre enregistrées dans src/test/resources/judilibre/.
 */
class McpFormatTest {

    static final ObjectMapper M = new ObjectMapper();

    static JsonNode fixture(String name) throws Exception {
        try (var in = McpFormatTest.class.getResourceAsStream("/judilibre/" + name)) {
            return M.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    // ------------------------------------------------------------------ texte

    @Test
    void stripHtmlRetireLesBalisesDecodeLesEntitesEtNormaliseLesBlancs() {
        assertEquals("Tout fait quelconque\n\nde l'homme",
                Texts.stripHtml("<p>Tout fait&nbsp;quelconque</p><br/>de l&#39;homme"));
        assertEquals("indemnité de **licenciement**", Texts.highlight("indemnité de <em>licenciement</em>"));
        assertEquals("", Texts.stripHtml(null));
    }

    @Test
    void chunkCoupeAuxLignesEtIndiqueLaSuite() {
        String t = "a\n".repeat(30);
        assertTrue(Texts.chunk(t, 0, 20).contains("debut=20"));
        assertTrue(Texts.chunk(t, 20, 20).startsWith("[… suite, caractères 20"));
        assertEquals("court", Texts.chunk("court", 0, 20));
        assertEquals("45 s", Texts.humanDelay(45));
        assertEquals("10 min", Texts.humanDelay(600));
        assertEquals("4 h 10 min", Texts.humanDelay(15000));
    }

    @Test
    void fmtDateAccepteMillisecondesEtIso() {
        assertEquals("1970-01-01", Texts.fmtDate(M.readTree("0")));
        assertEquals("2016-10-01", Texts.fmtDate(M.readTree("\"2016-10-01T00:00:00Z\"")));
        assertEquals("", Texts.fmtDate(M.readTree("null")));
    }

    // ------------------------------------------------------------------ paramètres

    static final Params P = new Params(M)
            .add("q", Params.Param.string(null).required())
            .add("n", Params.Param.integer(null).between(1, 50))
            .add("ok", Params.Param.bool(null))
            .add("l", Params.Param.strings(null).oneOf(List.of("cc", "ca")))
            .add("f", Params.Param.string(null).oneOf(List.of("ALL", "CODE_ETAT")))
            .add("d", Params.Param.string("Date").date(true));

    @Test
    void schemaJsonGenere() {
        JsonNode s = P.inputSchema();
        assertEquals("[\"q\"]", s.path("required").toString());
        assertEquals("[\"cc\",\"ca\"]", s.path("properties").path("l").path("items").path("enum").toString());
        assertEquals("[\"ALL\",\"CODE_ETAT\"]", s.path("properties").path("f").path("enum").toString());
        assertEquals("^\\d{4}-\\d{2}-\\d{2}$", s.path("properties").path("d").path("pattern").asString());
        assertEquals("Date (AAAA-MM-JJ)", s.path("properties").path("d").path("description").asString());
        assertEquals(1, s.path("properties").path("n").path("minimum").asInt());
        assertEquals(50, s.path("properties").path("n").path("maximum").asInt());
        assertEquals("array", s.path("properties").path("l").path("type").asString());
    }

    @Test
    void argumentsConvertisControlesVidesIgnoresInconnus() {
        Map<String, Object> a = P.parse(M.readTree(
                "{\"q\":\" mot \",\"n\":\"3.7\",\"ok\":\"false\",\"l\":\"CC, ca\",\"f\":\"code_etat\",\"d\":\"2024-01-31\",\"inconnu\":1,\"vide\":\"\"}"));
        assertEquals(Map.of("q", "mot", "n", 3, "ok", false, "l", List.of("cc", "ca"), "f", "CODE_ETAT", "d", "2024-01-31"), a);
        assertEquals(Map.of("q", "x"), P.parse(M.readTree("{\"q\":\"x\",\"n\":\"\",\"f\":null}")));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> P.parse(M.readTree("{}"))).getMessage()
                .contains("« q » obligatoire"));
        assertThrows(IllegalArgumentException.class, () -> P.parse(M.readTree("{\"q\":\"x\",\"f\":\"AUTRE\"}")));
        assertThrows(IllegalArgumentException.class, () -> P.parse(M.readTree("{\"q\":\"x\",\"l\":[\"cc\",\"tj\"]}")));
        assertThrows(IllegalArgumentException.class, () -> P.parse(M.readTree("{\"q\":\"x\",\"d\":\"31/01/2024\"}")));
        assertThrows(IllegalArgumentException.class, () -> P.parse(M.readTree("{\"q\":\"x\",\"n\":\"dix\"}")));
        assertEquals(10, Params.clampInt(null, 1, 50, 10));
        assertEquals(50, Params.clampInt(500, 1, 50, 10));
        assertEquals(1, Params.clampInt(0, 1, 50, 10));
    }

    // ------------------------------------------------------------------ Légifrance

    @Test
    void routeDeConsultationSelonLePrefixe() {
        assertEquals(LegifranceTools.Kind.ARTICLE, LegifranceTools.consultRoute("LEGIARTI000032041571").kind());
        assertEquals(LegifranceTools.Kind.PART, LegifranceTools.consultRoute("LEGITEXT000006070721_01-01-2020").kind());
        assertEquals(LegifranceTools.Kind.SECTION, LegifranceTools.consultRoute("LEGISCTA000006386950").kind());
        assertEquals(LegifranceTools.Kind.NOT_SERVED, LegifranceTools.consultRoute("JORFTEXT000000886460").kind());
        assertEquals("LEGIARTI000032041571", LegifranceTools.cleanId("LEGIARTI000032041571_01-01-2020"));
        assertThrows(IllegalArgumentException.class, () -> LegifranceTools.consultRoute("n'importe quoi"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> LegifranceTools.consultRoute("ABCDTEXT000001"))
                .getMessage().contains("non pris en charge : ABCDTEXT"));
    }

    @Test
    void articleMisEnForme() {
        JsonNode a = M.readTree("""
                {"id":"LEGIARTI000032041571","cid":"LEGIARTI1","num":"1240","etat":"VIGUEUR",
                 "dateDebut":1475280000000,"dateFin":32503651200000,
                 "textTitles":[{"titre":"Code civil"}],
                 "texteHtml":"<p>Tout fait quelconque de l'homme…</p>"}""");
        assertEquals("Article 1240 — Code civil — VIGUEUR — en vigueur du 2016-10-01\n"
                + "id : LEGIARTI000032041571 (cid LEGIARTI1)\n\n"
                + "Tout fait quelconque de l'homme…", LegifranceTools.formatArticle(a));
        JsonNode old = M.readTree("""
                {"num":"1382","dateDebut":"1804-02-09","dateFin":"2016-10-01","texte":"Corps"}""");
        assertTrue(LegifranceTools.formatArticle(old).contains("en vigueur du 1804-02-09 au 2016-10-01"));
        JsonNode root = M.readTree("{\"article\":{\"num\":\"1\"},\"executionTime\":0}");
        assertTrue(LegifranceTools.formatConsult(root).startsWith("Article 1"));
    }

    @Test
    void articleAvecUrlPublique() {
        JsonNode code = M.readTree("""
                {"id":"LEGIARTI000006422426","num":"180","etat":"VIGUEUR",
                 "textTitles":[{"titre":"Code civil","nature":"CODE"}],"texte":"Corps"}""");
        assertTrue(LegifranceTools.formatArticle(code)
                .contains("url : https://www.legifrance.gouv.fr/codes/article_lc/LEGIARTI000006422426"));
        JsonNode loda = M.readTree("""
                {"id":"LEGIARTI000006326898","num":"3","etat":"ABROGE",
                 "textTitles":[{"titre":"Arrêté","nature":"ARRETE"}],"texte":"Corps"}""");
        assertTrue(LegifranceTools.formatArticle(loda)
                .contains("url : https://www.legifrance.gouv.fr/loda/article_lc/LEGIARTI000006326898"));
        // nature du texte inconnue : pas de lien inventé
        JsonNode sansNature = M.readTree("""
                {"id":"LEGIARTI000000000001","num":"1","textTitles":[{"titre":"Texte"}],"texte":"Corps"}""");
        assertTrue(!LegifranceTools.formatArticle(sansNature).contains("url :"));
    }

    @Test
    void arborescenceSectionsEtArticles() {
        JsonNode tree = M.readTree("""
                {"title":"Code civil","id":"LEGITEXT000006070721",
                 "sections":[{"title":"Livre III","sections":[{"title":"Titre III",
                    "articles":[{"num":"1240","id":"LEGIARTI1","content":"<p>Texte 1240</p>"},
                                {"num":"1382","id":"LEGIARTI2","etat":"ABROGE"}]}]}],
                 "articles":[{"num":"preliminaire","id":"LEGIARTI0"}]}""");
        assertEquals("""
                Code civil
                id : LEGITEXT000006070721

                ## Livre III

                ### Titre III

                Article 1240 — LEGIARTI1
                Texte 1240

                Article 1382 (ABROGE) — LEGIARTI2

                Article preliminaire — LEGIARTI0""", LegifranceTools.formatTree(tree));
        JsonNode wrapped = M.readTree("{\"title\":\"Titre\",\"text\":{\"texte\":\"Corps\"}}");
        assertEquals("Titre\n\nCorps", LegifranceTools.formatConsult(wrapped), "titre repris de l'enveloppe");
    }

    // ------------------------------------------------------------------ Légifrance : recherche

    @Test
    void requeteSearchDepuisLesArguments() {
        Map<String, Object> args = Map.of("recherche", "1240", "fond", "code_etat", "champ", "num_article",
                "code", "Code civil", "type_recherche", "un_des_mots", "page", 2, "taille", 5,
                "date_debut", "2015-01-01", "date_fin", "2018-12-31");
        tools.jackson.databind.node.ObjectNode req = LegifranceTools.searchRequest(args, M);
        assertEquals("CODE_ETAT", req.path("fond").asString());
        assertTrue(req.path("enVigueur").asBoolean());
        JsonNode champ = req.path("recherche").path("champs").get(0);
        assertEquals("NUM_ARTICLE", champ.path("typeChamp").asString());
        assertEquals("1240", champ.path("criteres").get(0).path("valeur").asString());
        assertEquals("UN_DES_MOTS", champ.path("criteres").get(0).path("typeRecherche").asString());
        assertEquals(2, req.path("recherche").path("pageNumber").asInt());
        assertEquals(5, req.path("recherche").path("pageSize").asInt());
        JsonNode filtres = req.path("recherche").path("filtres");
        assertEquals("TEXT_NOM_CODE", filtres.get(0).path("facette").asString());
        assertEquals("Code civil", filtres.get(0).path("valeurs").get(0).asString());
        assertEquals("DATE_VERSION", filtres.get(1).path("facette").asString());
        assertEquals("2015-01-01", filtres.get(1).path("dates").path("start").asString());
        // fonds sans données : erreur lisible avec l'alternative Judilibre
        ToolError e = assertThrows(ToolError.class, () -> LegifranceTools.searchRequest(
                Map.of("recherche", "x", "fond", "JURI"), M));
        assertTrue(e.getMessage().contains("judilibre_rechercher"), e.getMessage());
    }

    @Test
    void reponseSearchMiseEnForme() throws Exception {
        JsonNode r = M.readTree("""
            {"totalResultNumber":12,"results":[
              {"titles":[{"id":"LEGISCTA1","title":"Code civil"},
                         {"id":"LEGITEXT1_01-01-2018","cid":"LEGITEXT1","title":"Code civil",
                          "legalStatus":"VIGUEUR","nature":"CODE"}],
               "nature":"CODE","etat":"VIGUEUR","moreArticle":true,"moreArticlesCount":10,
               "sections":[{"id":"LEGISCTA1","title":"Chapitre Ier","extracts":[
                 {"id":"LEGIARTI000032041571","num":"1240","legalStatus":"VIGUEUR",
                  "values":["[...]un <mark>dommage</mark> certain[...]"],"type":"articles"},
                 {"id":"LEGIARTI000006437044","num":"1240","legalStatus":"MODIFIE",
                  "values":["[...]ancienne version[...]"],"type":"articles"}]}]}]}""");
        String txt = LegifranceTools.formatSearch(r, 1, 10);
        assertTrue(txt.startsWith("12 texte(s) Légifrance (page 1)."), txt);
        assertTrue(txt.contains("1. Code civil — CODE — VIGUEUR"), txt);
        assertTrue(txt.contains("Article 1240 — LEGIARTI000032041571"), txt);
        assertTrue(txt.contains("Article 1240 (MODIFIE) — LEGIARTI000006437044"), txt);
        assertTrue(txt.contains("**dommage**"), txt);
        assertTrue(txt.contains("10 autre(s) article(s)"), txt);
        assertTrue(txt.contains("Page suivante : page=2."), txt);
        // dernière page : pas de « page suivante »
        assertFalse(LegifranceTools.formatSearch(r, 2, 10).contains("Page suivante"));
        JsonNode vide = M.readTree("{\"totalResultNumber\":0,\"results\":[]}");
        assertEquals("0 texte(s) Légifrance.", LegifranceTools.formatSearch(vide, 1, 10));
    }

    // ------------------------------------------------------------------ Judilibre (suite)

    @Test
    void queryDeSearchDefautsEtBornes() {
        Map<String, Object> q = new JudilibreTools.SearchQ("licenciement", null, List.of("soc"), null, null,
                null, "2020-01-01", null, null, null, null, null, null, null).toQuery();
        assertEquals(List.of("cc"), q.get("jurisdiction"));
        assertEquals(List.of("soc"), q.get("chamber"));
        assertEquals("2020-01-01", q.get("date_start"));
        assertEquals("and", q.get("operator"));
        assertEquals("scorepub", q.get("sort"));
        assertEquals(0, q.get("page"));
        assertEquals(10, q.get("page_size"));
        assertEquals(50, new JudilibreTools.SearchQ("x", null, null, null, null, null, null, null, null,
                null, null, null, null, 500).toQuery().get("page_size"));
        assertEquals(List.of("ca", "tj"), new JudilibreTools.SearchQ("x", List.of("ca", "tj"), null, null,
                null, null, null, null, null, null, null, null, null, null).toQuery().get("jurisdiction"));
    }

    @Test
    void urlAmontTableauxRepertesVidesOmises() {
        Map<String, Object> q = new java.util.LinkedHashMap<>();
        q.put("query", "x y");
        q.put("jurisdiction", List.of("cc", "ca"));
        q.put("vide", "");
        q.put("absent", null);
        q.put("page", 0);
        assertEquals("https://api.test/judilibre/search?query=x+y&jurisdiction=cc&jurisdiction=ca&page=0",
                JudilibreUpstream.buildUrl("https://api.test", "/judilibre/search", q));
    }

    @Test
    void articlePhrase() {
        assertEquals("L. 452-1 du code de la sécurité sociale",
                JudilibreTools.articlePhrase("L452-1", "Code de la sécurité sociale"));
        assertEquals("1240 du code civil", JudilibreTools.articlePhrase("1240", "Code civil"));
        assertEquals("R. 4624-42 du code du travail", JudilibreTools.articlePhrase("R. 4624-42", "Code du travail"));
    }

    @Test
    void referenceCourte() {
        JsonNode d = M.readTree("{\"jurisdiction\":\"cc\",\"chamber\":\"soc\",\"number\":\"13-11.789\",\"decision_date\":\"2014-10-08\"}");
        assertEquals("Cass. soc., 2014-10-08, n° 13-11.789", JudilibreTools.reference(d));
        assertEquals("Cour de cassation, Chambre sociale, 2014-10-08, n° 13-11.789",
                JudilibreTools.reference(M.readTree("{\"jurisdiction\":\"Cour de cassation\",\"chamber\":\"Chambre sociale\",\"number\":\"13-11.789\",\"decision_date\":\"2014-10-08\"}")));
        assertEquals("CA Lyon, 2024-01-02",
                JudilibreTools.reference(M.readTree("{\"jurisdiction\":\"ca\",\"chamber\":\"soc\",\"location\":\"ca_lyon\",\"decision_date\":\"2024-01-02\"}")));
        assertEquals("", JudilibreTools.siege("tj69123"));
        assertEquals("Aix-Provence", JudilibreTools.siege("ca_aix_provence"));
    }

    @Test
    void reponseReelleDeSearch() throws Exception {
        JsonNode r = fixture("judilibre-search.json");
        String txt = JudilibreTools.formatSearch(r);
        JsonNode first = r.path("results").get(0);
        assertTrue(txt.startsWith(r.path("total").asInt() + " décision(s) Judilibre (page 0)."), txt.substring(0, 60));
        assertTrue(txt.contains("id : " + first.path("id").asString() + " · " + first.path("ecli").asString()));
        assertTrue(txt.contains("   url : https://www.courdecassation.fr/decision/" + first.path("id").asString()), "lien de chaque décision");
        assertTrue(txt.contains(JudilibreTools.reference(first)));
        assertTrue(txt.contains("**"), "surlignage");
        assertTrue(txt.contains("Page suivante : page=1."));
        assertTrue(!txt.contains("<em>"));
    }

    @Test
    void reponseReelleDeDecision() throws Exception {
        String txt = JudilibreTools.formatDecision(fixture("judilibre-decision.json"));
        assertTrue(txt.startsWith("Cour de cassation, Deuxième chambre civile, 2020-01-23, n° 18-19.080\n"
                + "id : 5fca5db8be79ae407b0af0ae · ECLI:FR:CCASS:2020:C200085\n"
                + "url : https://www.courdecassation.fr/decision/5fca5db8be79ae407b0af0ae"), txt.substring(0, 200));
        assertEquals("", JudilibreTools.decisionUrl(M.createObjectNode()), "sans identifiant : pas de lien inventé");
        assertTrue(txt.contains("publication : Publié au Bulletin"));
        assertTrue(txt.contains("Visa : Article L. 431-2 et L. 441-2 du code de la sécurité sociale."));
        assertTrue(!txt.contains("<a ") && !txt.contains("href="), "liens HTML du visa retirés");
        assertTrue(txt.contains("COUR DE CASSATION"));
    }

    @Test
    void reponseReelleDeTaxonomie() throws Exception {
        String txt = new JudilibreTools(M, null).formatTaxonomy("chamber", fixture("judilibre-taxonomy-chamber.json"));
        assertTrue(txt.startsWith("Taxonomie « chamber » :\n"));
        assertTrue(txt.contains("- soc : Chambre sociale"));
    }
}
