package fr.alex_app.mcp.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import fr.alex_app.mcp.api.NotImplementedException;
import fr.alex_app.mcp.consult.Contexte;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Fonctions pures de la recherche Légifrance : requête contrat → DSL Elasticsearch, assemblage de la
 * réponse au format PISTE (réponses ES simulées, lignes Postgres simulées), surlignage des titres.
 * La parité de bout en bout avec la vraie API : tools/piste/compare.py (références search-*.json).
 */
class SearchServiceTest {

    static final ObjectMapper M = new ObjectMapper();

    static ObjectNode req(String fond, String typeChamp, String valeur, String typeRecherche) {
        ObjectNode r = M.createObjectNode();
        r.put("fond", fond);
        ObjectNode recherche = r.putObject("recherche");
        ObjectNode champ = recherche.putArray("champs").addObject();
        champ.put("typeChamp", typeChamp);
        ObjectNode critere = champ.putArray("criteres").addObject();
        critere.put("valeur", valeur);
        critere.put("operateur", "ET");
        critere.put("typeRecherche", typeRecherche);
        recherche.put("pageNumber", 1);
        recherche.put("pageSize", 10);
        return r;
    }

    static SearchService.Spec parse(ObjectNode r) {
        return SearchService.parse(r, M);
    }

    // ------------------------------------------------------------------ parse

    @Test
    void parseDefautsEtFonds() {
        SearchService.Spec s = parse(req("CODE_ETAT", "ALL", "responsabilité civile", "TOUS_LES_MOTS_DANS_UN_CHAMP"));
        assertEquals("CODE_ETAT", s.fond());
        assertTrue(s.enVigueur());
        assertEquals(1, s.page());
        assertEquals(10, s.pageSize());
        assertEquals(List.of("responsabilité", "civile"), s.terms());
        assertTrue(s.searchTextes());
        // _DATE : les versions passées aussi (branche non_vigueur incluse)
        assertFalse(parse(req("CODE_DATE", "ALL", "x", "UN_DES_MOTS")).enVigueur());
        assertFalse(parse(req("CODE_ETAT", "NUM_ARTICLE", "1240", "UN_DES_MOTS")).searchTextes());
        // les numéros ne deviennent pas des termes de surlignage
        assertTrue(parse(req("CODE_ETAT", "NUM_ARTICLE", "1240", "UN_DES_MOTS")).terms().isEmpty());
    }

    @Test
    void parseErreursLisibles() {
        assertThrows(NotImplementedException.class, () -> parse(req("JURI", "ALL", "x", "UN_DES_MOTS")));
        assertThrows(NotImplementedException.class, () -> parse(req("JORF", "ALL", "x", "UN_DES_MOTS")));
        ObjectNode vide = M.createObjectNode();
        vide.put("fond", "ALL");
        vide.putObject("recherche");
        assertThrows(IllegalArgumentException.class, () -> parse(vide));
        ObjectNode page = req("ALL", "ALL", "x", "UN_DES_MOTS");
        ((ObjectNode) page.path("recherche")).put("pageNumber", 10000);
        assertThrows(IllegalArgumentException.class, () -> parse(page));
    }

    // ------------------------------------------------------------------ requêtes ES

    @Test
    void requeteNumeroArticle() {
        ObjectNode q = SearchService.articleQuery(parse(req("CODE_ETAT", "NUM_ARTICLE", "1240", "UN_DES_MOTS")), M);
        JsonNode term = q.path("query").path("bool").path("must").get(0).path("bool").path("must").get(0)
                .path("bool").path("should").get(0).path("term");
        assertEquals("1240", term.path("num").asString());
        assertEquals("texte_cid", q.path("collapse").path("field").asString());
        assertEquals(3, q.path("collapse").path("inner_hits").path("size").asInt());
        assertEquals("texte_cid", q.path("aggs").path("textes").path("terms").path("field").asString());
        // CODE_ETAT : la branche en vigueur seulement
        JsonNode fond = q.path("query").path("bool").path("filter").get(0).path("terms").path("fond");
        assertEquals(1, fond.size());
        assertEquals("code_en_vigueur", fond.get(0).asString());
    }

    @Test
    void requeteTexteSelonLeTypeRecherche() {
        JsonNode mm = SearchService.articleQuery(parse(req("ALL", "ALL", "faute inexcusable", "TOUS_LES_MOTS_DANS_UN_CHAMP")), M)
                .path("query").path("bool").path("must").get(0).path("bool").path("must").get(0).path("bool").path("must").get(0).path("multi_match");
        assertEquals("and", mm.path("operator").asString());
        assertTrue(mm.path("fields").toString().contains("contenu"));
        JsonNode ou = SearchService.articleQuery(parse(req("ALL", "ALL", "faute inexcusable", "UN_DES_MOTS")), M)
                .path("query").path("bool").path("must").get(0).path("bool").path("must").get(0).path("bool").path("must").get(0).path("multi_match");
        assertEquals("or", ou.path("operator").asString());
        JsonNode exact = SearchService.articleQuery(parse(req("ALL", "ALL", "faute inexcusable", "EXACTE")), M)
                .path("query").path("bool").path("must").get(0).path("bool").path("must").get(0).path("bool");
        assertEquals(1, exact.path("minimum_should_match").asInt());
        assertTrue(exact.path("should").toString().contains("contenu.exact"));
        JsonNode aucun = SearchService.articleQuery(parse(req("ALL", "ALL", "faute", "AUCUN_DES_MOTS")), M)
                .path("query").path("bool").path("must").get(0).path("bool").path("must").get(0).path("bool");
        assertTrue(aucun.path("must_not").toString().contains("multi_match"));
    }

    @Test
    void requeteFiltres() {
        ObjectNode r = req("CODE_ETAT", "ALL", "divorce", "UN_DES_MOTS");
        ArrayNode filtres = ((ObjectNode) r.path("recherche")).putArray("filtres");
        ObjectNode code = filtres.addObject();
        code.put("facette", "TEXT_NOM_CODE");
        code.putArray("valeurs").add("Code civil");
        ObjectNode dates = filtres.addObject();
        dates.put("facette", "DATE_VERSION");
        dates.putObject("dates").put("start", "2015-01-01").put("end", "2018-12-31");
        ObjectNode q = SearchService.articleQuery(parse(r), M);
        String query = q.path("query").path("bool").path("filter").toString();
        assertTrue(query.contains("texte_titre.exact"), query);
        assertTrue(query.contains("Code civil"), query);
        // le filtre de nom de code est une clause bool valide (should enveloppé)
        JsonNode codeFilter = q.path("query").path("bool").path("filter").get(1);
        assertEquals(1, codeFilter.path("bool").path("minimum_should_match").asInt());
        assertTrue(codeFilter.path("bool").path("should").get(0).has("match_phrase"));
        assertTrue(query.contains("\"date_debut\":{\"lte\":\"2018-12-31\"}"), query);
        assertTrue(query.contains("\"date_fin\":{\"gte\":\"2015-01-01\"}"), query);
        // CODE_DATE sans enVigueur : les deux branches code
        ObjectNode qd = SearchService.articleQuery(parse(req("CODE_DATE", "ALL", "divorce", "UN_DES_MOTS")), M);
        assertTrue(qd.path("query").path("bool").path("filter").get(0).path("terms").path("fond").toString().contains("code_non_vigueur"));
    }

    @Test
    void requeteEnVigueurVersionsDuJourSeulement() {
        // CODE_ETAT (en vigueur par défaut) : seules les versions en vigueur le jour de la recherche, pas les
        // versions passées que le fonds code_en_vigueur contient aussi (CPC 905 : 12 versions, une seule en vigueur)
        LocalDate jour = LocalDate.of(2026, 12, 29);
        String filtre = SearchService.articleQuery(parse(req("CODE_ETAT", "NUM_ARTICLE", "905", "UN_DES_MOTS")), M, jour)
                .path("query").path("bool").path("filter").toString();
        assertTrue(filtre.contains("{\"range\":{\"date_debut\":{\"lte\":\"2026-12-29\"}}}"), filtre);
        assertTrue(filtre.contains("{\"range\":{\"date_fin\":{\"gt\":\"2026-12-29\"}}}"), filtre);
        // historique demandé (CODE_DATE, en_vigueur=false) : toutes les versions
        assertFalse(SearchService.articleQuery(parse(req("CODE_DATE", "NUM_ARTICLE", "905", "UN_DES_MOTS")), M, jour)
                .path("query").path("bool").path("filter").toString().contains("date_fin"));
        // période de version donnée : elle seule s'applique, pas la date du jour
        ObjectNode r = req("CODE_ETAT", "NUM_ARTICLE", "905", "UN_DES_MOTS");
        ObjectNode dates = ((ObjectNode) r.path("recherche")).putArray("filtres").addObject();
        dates.put("facette", "DATE_VERSION");
        dates.putObject("dates").put("start", "2020-01-01").put("end", "2020-12-31");
        String periode = SearchService.articleQuery(parse(r), M, jour).path("query").path("bool").path("filter").toString();
        assertFalse(periode.contains("2026-12-29"), periode);
        assertTrue(periode.contains("\"date_fin\":{\"gte\":\"2020-01-01\"}"), periode);
    }

    @Test
    void requeteTextes() {
        ObjectNode q = SearchService.texteQuery(parse(req("LODA_ETAT", "ALL", "divorce", "UN_DES_MOTS")), M);
        assertEquals("cid", q.path("collapse").path("field").asString());
        assertTrue(q.path("query").path("bool").path("must").get(0).path("bool").path("must").get(0).path("bool").path("must").get(0)
                .path("multi_match").path("fields").toString().contains("titrefull"));
        assertTrue(q.path("query").path("bool").path("filter").toString().contains("TNC_en_vigueur"));
    }

    // ------------------------------------------------------------------ assemblage (format PISTE)

    static ObjectNode esArticles() {
        return (ObjectNode) M.readTree("""
            {"hits":{"hits":[
              {"_id":"A1","_score":2.0,"_source":{"texte_cid":"T1","texte_titre":"Code civil","texte_nature":"CODE"},
               "inner_hits":{"articles":{"hits":{"total":{"value":5},"hits":[
                  {"_id":"A1","highlight":{"contenu":["un <mark>divorce</mark> certain"]}},
                  {"_id":"A2"}]}}}},
              {"_id":"A3","_score":1.0,"_source":{"texte_cid":"T2"},
               "inner_hits":{"articles":{"hits":{"total":{"value":1},"hits":[{"_id":"A3"}]}}}}],
              "total":{"value":6}},
             "aggregations":{
               "textes":{"buckets":[{"key":"T1","doc_count":5},{"key":"T2","doc_count":1}]},
               "etats":{"buckets":[{"key":"VIGUEUR","doc_count":4},{"key":"MODIFIE","doc_count":2}]}}}
            """);
    }

    static ObjectNode esTextes() {
        return (ObjectNode) M.readTree("""
            {"hits":{"hits":[{"_id":"T3","_score":0.5,"_source":{"cid":"T3"}}]},
             "aggregations":{"cids":{"buckets":[{"key":"T3","doc_count":1}]}}}
            """);
    }

    static Map<String, Map<String, Object>> articles() {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        out.put("A1", row("id", "A1", "num", "1240", "etat", "VIGUEUR", "date_debut", "2016-10-01",
                "date_fin", "2999-01-01", "bloc_textuel", "<p>Tout fait quelconque de l'homme.</p>", "contexte", "{}"));
        out.put("A2", row("id", "A2", "num", "1240", "etat", "MODIFIE", "date_debut", "1804-03-21",
                "date_fin", "2016-10-01", "bloc_textuel", "<p>Ancienne version.</p>", "contexte", "{}"));
        out.put("A3", row("id", "A3", "num", "5", "etat", "VIGUEUR", "date_debut", "2000-01-01",
                "date_fin", "2999-01-01", "bloc_textuel", "<p>Article cinq.</p>"));
        return out;
    }

    static Map<String, Map<String, Object>> textes() {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        out.put("T1", row("id", "LEGITEXT1", "cid", "T1", "titre", "Code civil", "nature", "CODE",
                "etat", "VIGUEUR", "date_debut", "2018-01-01", "date_fin", "2999-01-01"));
        out.put("T2", row("id", "LEGITEXT2", "cid", "T2", "titre", "Code de procédure civile", "nature", "CODE",
                "etat", "VIGUEUR", "date_debut", "1976-01-01", "date_fin", "2999-01-01"));
        out.put("T3", row("id", "LEGITEXT3", "cid", "T3", "titre", "Décret relatif au divorce", "nature", "DECRET",
                "etat", "VIGUEUR", "num", "2020-1641", "nor", "JUSC2031719D",
                "date_debut", "2020-12-24", "date_fin", "2999-01-01"));
        return out;
    }

    static Map<String, Object> row(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            out.put((String) kv[i], kv[i + 1]);
        }
        return out;
    }

    @Test
    void assemblageFormatPiste() {
        SearchService.Spec spec = parse(req("CODE_ETAT", "ALL", "divorce", "UN_DES_MOTS"));
        ObjectNode r = SearchService.assemble(spec, esArticles(), esTextes(), articles(), textes(), Map.of(), 1_800_000, M, null);
        assertEquals(3, r.path("totalResultNumber").asLong());
        assertEquals(0, r.path("totalArticleResultNumber").asLong());
        assertEquals("DEFAUT", r.path("typePagination").asString());
        JsonNode results = r.path("results");
        assertEquals(3, results.size());

        JsonNode civil = results.get(0);
        assertEquals("data_text_arti", civil.path("type").asString());
        assertEquals("CODE", civil.path("nature").asString());
        assertEquals("LEGI", civil.path("origin").asString());
        assertEquals("VIGUEUR", civil.path("etat").asString());
        assertEquals("2016-10-01T00:00:00.000+0000", civil.path("date").asString());
        assertEquals(3, civil.path("moreArticlesCount").asLong());
        assertTrue(civil.path("moreArticle").asBoolean());
        // titles : une entrée de section par extrait, puis le texte (id daté, cid, nature, etat)
        assertEquals(3, civil.path("titles").size());
        JsonNode tt = civil.path("titles").get(2);
        assertEquals("LEGITEXT1_01-01-2018", tt.path("id").asString());
        assertEquals("T1", tt.path("cid").asString());
        assertEquals("CODE", tt.path("nature").asString());
        // sans CONTEXTE (contexte null en test pur) : une section par extrait, id null
        assertEquals("1804-03-21T00:00:00.000+0000", civil.path("sections").get(1).path("extracts").get(0)
                .path("dateDebut").asString());
        JsonNode e1 = civil.path("sections").get(0).path("extracts").get(0);
        assertEquals("A1", e1.path("id").asString());
        assertEquals("1240", e1.path("num").asString());
        assertEquals("articles", e1.path("type").asString());
        assertEquals("[...]un <mark>divorce</mark> certain[...]", e1.path("values").get(0).asString());
        // sans surlignage ES : le début du contenu, coupé à 150 caractères
        JsonNode e2 = civil.path("sections").get(1).path("extracts").get(0);
        assertEquals("[...]Ancienne version.[...]", e2.path("values").get(0).asString());
        assertEquals("2016-10-01T00:00:00.000+0000", e2.path("dateVersion").asString());

        // le texte trouvé par son titre seul : pseudo-section « Titre », pas d'article
        JsonNode decret = results.get(2);
        assertEquals("DECRET", decret.path("nature").asString());
        assertEquals("2020-1641", decret.path("num").asString());
        assertEquals("JUSC2031719D", decret.path("nor").asString());
        assertTrue(decret.path("date").isNull());
        JsonNode ex = decret.path("sections").get(0).path("extracts").get(0);
        assertEquals("Titre", ex.path("searchFieldName").asString());
        assertTrue(ex.path("values").get(0).asString().contains("<mark>divorce</mark>"));
        assertEquals(1, decret.path("titles").size());

        // facettes CODE : TEXT_NOM_CODE, ARTICLE_LEGAL_STATUS (sans DEPLACE), TEXT_LEGAL_STATUS, FOND
        JsonNode facets = r.path("facets");
        assertEquals("TEXT_NOM_CODE", facets.get(0).path("facetElem").asString());
        assertEquals(1, facets.get(0).path("values").path("Code civil").asLong());
        assertEquals("ARTICLE_LEGAL_STATUS", facets.get(1).path("facetElem").asString());
        assertEquals(4, facets.get(1).path("values").path("VIGUEUR").asLong());
        assertEquals(2, facets.get(1).path("values").path("MODIFIE").asLong());
        assertEquals(0, facets.get(1).path("values").path("ABROGE").asLong());
        assertFalse(facets.get(1).path("values").has("DEPLACE"));
        assertEquals(6, facets.get(1).path("totalElement").asLong());
        assertEquals("TEXT_LEGAL_STATUS", facets.get(2).path("facetElem").asString());
        assertEquals("FOND", facets.get(3).path("facetElem").asString());
        assertEquals(1_800_000, facets.get(3).path("values").path("LEGI").asLong());
        assertEquals(0, facets.get(3).path("values").path("JORF").asLong());
    }

    @Test
    void assemblageLodaFacettesNature() {
        SearchService.Spec spec = parse(req("LODA_ETAT", "ALL", "divorce", "UN_DES_MOTS"));
        ObjectNode r = SearchService.assemble(spec, esArticles(), esTextes(), articles(), textes(), Map.of(), 100, M, null);
        JsonNode facets = r.path("facets");
        assertEquals("TEXT_LEGAL_STATUS", facets.get(0).path("facetElem").asString());
        assertEquals("ARTICLE_LEGAL_STATUS", facets.get(1).path("facetElem").asString());
        assertTrue(facets.get(1).path("values").has("DEPLACE"));
        assertEquals("FOND", facets.get(2).path("facetElem").asString());
        assertEquals("TEXT_NATURE", facets.get(3).path("facetElem").asString());
        assertEquals(1, facets.get(3).path("values").path("DECRET").asLong());
        assertEquals(0, facets.get(3).path("values").path("LOI").asLong());
    }

    @Test
    void assemblageVide() {
        SearchService.Spec spec = parse(req("ALL", "ALL", "zzqqxx", "UN_DES_MOTS"));
        ObjectNode vide = M.createObjectNode();
        vide.putObject("hits").putArray("hits");
        vide.putObject("aggregations").putObject("textes").putArray("buckets");
        ObjectNode r = SearchService.assemble(spec, vide, null, Map.of(), Map.of(), Map.of(), 0, M, null);
        assertEquals(0, r.path("totalResultNumber").asLong());
        assertEquals(0, r.path("results").size());
        assertEquals("DEFAUT", r.path("typePagination").asString());
    }

    @Test
    void filtreCodePaginationArticle() {
        ObjectNode r = req("CODE_ETAT", "NUM_ARTICLE", "1240", "UN_DES_MOTS");
        ObjectNode f = ((ObjectNode) r.path("recherche")).putArray("filtres").addObject();
        f.put("facette", "TEXT_NOM_CODE");
        f.putArray("valeurs").add("Code civil");
        ObjectNode ar = esArticles();
        ((ObjectNode) ar.path("hits").path("total")).put("value", 7);
        ObjectNode out = SearchService.assemble(parse(r), ar, null, articles(), textes(), Map.of(), 3, M, null);
        assertEquals("ARTICLE", out.path("typePagination").asString());
        assertEquals(7, out.path("totalArticleResultNumber").asLong());
    }

    @Test
    void assemblageSansLigneTexteEnBase() {
        // le texte porteur n'est pas (encore) dans Postgres : le document ES porte son titre et sa nature,
        // l'article trouvé ne doit pas disparaître pour autant
        SearchService.Spec spec = parse(req("CODE_ETAT", "NUM_ARTICLE", "1240", "UN_DES_MOTS"));
        ObjectNode r = SearchService.assemble(spec, esArticles(), null, articles(), Map.of(), Map.of(), 3, M, null);
        assertEquals(2, r.path("totalResultNumber").asLong());
        assertEquals(2, r.path("results").size());
        JsonNode civil = r.path("results").get(0);
        assertEquals("Code civil", civil.path("titles").path(2).path("title").asString());
        assertEquals("CODE", civil.path("nature").asString());
        assertEquals("A1", civil.path("sections").get(0).path("extracts").get(0).path("id").asString());
    }

    @Test
    void sectionsRegroupeesParChronicleAvecLeTitreCourant() {
        // deux versions d'une même section (ids différents, cid commun) : un seul groupe, titre courant
        Contexte contexte = org.mockito.Mockito.mock(Contexte.class);
        ObjectNode section = M.createObjectNode();
        section.put("id", "LEGISCTA_VERSION_2009");
        section.put("cid", "LEGISCTA_CHRONICLE");
        section.put("titre", "Ancien titre de la section");
        org.mockito.Mockito.when(contexte.titresTM(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(List.of(section));
        SearchService.Spec spec = parse(req("CODE_ETAT", "ALL", "divorce", "UN_DES_MOTS"));
        ObjectNode r = SearchService.assemble(spec, esArticles(), null, articles(), textes(),
                Map.of("LEGISCTA_CHRONICLE", "Sous-section 4 : L'appel."), 3, M, contexte);
        JsonNode civil = r.path("results").get(0);
        assertEquals(1, civil.path("sections").size());
        JsonNode s = civil.path("sections").get(0);
        assertEquals("LEGISCTA_CHRONICLE", s.path("id").asString());
        assertEquals("Sous-section 4 : L'appel.", s.path("title").asString());
        assertEquals(2, s.path("extracts").size());
        // les entrées de titles portent le cid de la section
        assertEquals("LEGISCTA_CHRONICLE", civil.path("titles").get(0).path("cid").asString());
    }

    // ------------------------------------------------------------------ surlignage

    @Test
    void markTermsMotsEntiersAccentsEtFormesDerivees() {
        assertEquals("L'assurance de la <mark>responsabilité</mark> <mark>civile</mark>",
                SearchService.markTerms("L'assurance de la responsabilité civile", List.of("responsabilité", "civile")));
        assertEquals("<mark>Divorce</mark> et séparation", SearchService.markTerms("Divorce et séparation", List.of("divorce")));
        assertEquals("les <mark>divorces</mark> contentieux", SearchService.markTerms("les divorces contentieux", List.of("divorce")));
        assertEquals("la cheville", SearchService.markTerms("la cheville", List.of("ville")));
        assertEquals("", SearchService.markTerms("", List.of("x")));
        assertEquals("texte", SearchService.markTerms("texte", List.of()));
    }
}
