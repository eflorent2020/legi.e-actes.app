package fr.alex_app.mcp.search;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import co.elastic.clients.transport.rest5_client.low_level.Request;
import co.elastic.clients.transport.rest5_client.low_level.Response;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import org.jsoup.Jsoup;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import fr.alex_app.mcp.api.NotImplementedException;
import fr.alex_app.mcp.consult.Contexte;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Légifrance POST /search on the DILA open data: Elasticsearch finds and ranks the matching articles
 * (French analyzer, {@code .exact} sub-fields), Postgres gives their structure (section path, text title),
 * and the answer follows the live PISTE API (references backend/src/test/resources/piste/search-*.json):
 * results grouped by text ({@code data_text_arti}), sections with highlighted article extracts, facets.
 *
 * <p>Served funds: ALL, CODE_ETAT, CODE_DATE, LODA_ETAT, LODA_DATE (our {@code legi_articles} and
 * {@code legi_textes} indices). The other funds of the contract (JORF, JURI, CETAT, CONSTIT, KALI…) have no
 * data here: 501. Ranking, facet counts and full-text totals are index-specific: they follow our corpus,
 * not PISTE's (documented gaps in tools/piste/compare.py).
 */
@Service
public class SearchService {

    /** Funds we serve (the others answer 501: no such dataset in this deployment). */
    public static final Set<String> SERVED_FUNDS = Set.of("ALL", "CODE_ETAT", "CODE_DATE", "LODA_ETAT", "LODA_DATE");

    /** The legal-status facet keys, in PISTE's order (SearchExtract.legalStatus + DEPLACE for LODA). */
    static final List<String> LEGAL_STATUS = List.of("ABROGE", "ABROGE_DIFF", "ANNULE", "DENONCE", "DEPLACE",
            "DISJOINT", "INITIALE", "MODIFIE", "MODIFIE_MORT_NE", "PERIME", "REMPLACE", "SANS_ETAT", "SUBSTITUE",
            "TRANSFERE", "VIGUEUR", "VIGUEUR_DIFF", "VIGUEUR_ETEN", "VIGUEUR_NON_ETEN");
    /** CODE facets carry no DEPLACE (PISTE's CODE enum). */
    static final List<String> LEGAL_STATUS_CODE = LEGAL_STATUS.stream().filter(k -> !k.equals("DEPLACE")).toList();
    static final List<String> TEXT_NATURES = List.of("ACCORD_FONCTION_PUBLIQUE", "ARRETE", "AVIS", "CIRCULAIRE",
            "CODE", "CONSTITUTION", "CONVENTION", "DECISION", "DECLARATION", "DECRET", "DECRET_LOI", "DELIBERATION",
            "LOI", "ORDONNANCE");
    static final List<String> FONDS = List.of("ACCO", "CETAT", "CIRC", "CNIL", "CODE", "CONSTIT", "JORF", "JUFI",
            "JURI", "KALI", "LEGI");

    private static final DateTimeFormatter PISTE_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'00:00:00.000+0000");
    private static final DateTimeFormatter ID_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final LocalDate END = LocalDate.of(2999, 1, 1);
    /** Extracts shown per text; the rest is moreArticlesCount (PISTE shows a handful, not every article). */
    private static final int EXTRACTS_PER_TEXT = 3;
    /** Legal dates are French dates: « in force today » is today in Paris. */
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final int EXCERPT_CHARS = 150;
    /** Terms aggregation cap: beyond this, totals and text facets count the top texts only (documented). */
    private static final int FACET_TEXTS = 10_000;

    private final Rest5Client es;
    private final JdbcTemplate jdbc;
    private final Contexte contexte;
    private final ObjectMapper json;
    private final String prefix;

    public SearchService(Rest5Client es, JdbcTemplate jdbc, Contexte contexte, ObjectMapper json,
            @Value("${alex.alex_mcp.search.prefix}") String prefix) {
        this.es = es;
        this.jdbc = jdbc;
        this.contexte = contexte;
        this.json = json;
        this.prefix = prefix;
    }

    // ------------------------------------------------------------------ request

    /** A parsed /search request (pure, tested). */
    record Spec(String fond, boolean enVigueur, List<Champ> champs, List<Filtre> filtres, int page, int pageSize,
            List<String> terms) {

        boolean searchTextes() {
            return champs.stream().anyMatch(c -> !c.typeChamp().equals("NUM_ARTICLE") && !c.typeChamp().equals("ARTICLE"));
        }
    }

    record Champ(String typeChamp, String operateur, List<Critere> criteres) {
    }

    record Critere(String valeur, String typeRecherche, String operateur, List<Critere> sous) {
    }

    record Filtre(String facette, List<String> valeurs, String start, String end) {
    }

    static Spec parse(ObjectNode req, ObjectMapper json) {
        String fond = req.path("fond").asString("ALL").trim().toUpperCase();
        if (!SERVED_FUNDS.contains(fond)) {
            throw new NotImplementedException("POST /legifrance/search (fond " + fond + ")");
        }
        JsonNode recherche = req.path("recherche");
        boolean enVigueur = req.has("enVigueur") ? req.path("enVigueur").asBoolean(true)
                : !fond.endsWith("_DATE");
        List<Champ> champs = new ArrayList<>();
        List<String> terms = new ArrayList<>();
        for (JsonNode c : recherche.path("champs")) {
            String type = c.path("typeChamp").asString("ALL").trim().toUpperCase();
            boolean number = type.equals("NUM_ARTICLE") || type.equals("NUM") || type.equals("NOR");
            List<Critere> criteres = criteres(c.path("criteres"), number ? null : terms);
            if (criteres.isEmpty()) {
                continue;
            }
            champs.add(new Champ(type, operateur(c.path("operateur")), criteres));
        }
        if (champs.isEmpty()) {
            throw new IllegalArgumentException("Recherche vide : « recherche.champs » avec au moins un critère est requis.");
        }
        List<Filtre> filtres = new ArrayList<>();
        for (JsonNode f : recherche.path("filtres")) {
            String facette = f.path("facette").asString("").trim().toUpperCase();
            List<String> valeurs = new ArrayList<>();
            f.path("valeurs").forEach(v -> valeurs.add(v.asString("")));
            JsonNode dates = f.path("dates");
            filtres.add(new Filtre(facette, valeurs, dates.path("start").asString(null), dates.path("end").asString(null)));
        }
        int page = Math.max(1, recherche.path("pageNumber").asInt(1));
        int pageSize = Math.min(100, Math.max(1, recherche.path("pageSize").asInt(10)));
        if ((long) page * pageSize > 10_000) {
            throw new IllegalArgumentException("Pagination au-delà de 10 000 résultats non servie (pageNumber × pageSize).");
        }
        return new Spec(fond, enVigueur, champs, filtres, page, pageSize, terms);
    }

    private static List<Critere> criteres(JsonNode node, List<String> terms) {
        List<Critere> out = new ArrayList<>();
        for (JsonNode c : node) {
            String valeur = c.path("valeur").asString("").trim();
            List<Critere> sous = criteres(c.path("criteres"), terms);
            if (valeur.isEmpty() && sous.isEmpty()) {
                continue;
            }
            if (!valeur.isEmpty() && terms != null) {
                for (String w : valeur.split("\\s+")) {
                    if (w.length() >= 3) {
                        terms.add(w);
                    }
                }
            }
            out.add(new Critere(valeur, c.path("typeRecherche").asString("TOUS_LES_MOTS_DANS_UN_CHAMP").trim().toUpperCase(),
                    operateur(c.path("operateur")), sous));
        }
        return out;
    }

    private static String operateur(JsonNode n) {
        return "OU".equalsIgnoreCase(n.asString("ET")) ? "OU" : "ET";
    }

    // ------------------------------------------------------------------ Elasticsearch queries (pure, tested)

    /** The _search body for legi_articles: matching articles, collapsed by text, extracts as inner hits. */
    static ObjectNode articleQuery(Spec s, ObjectMapper json) {
        return articleQuery(s, json, LocalDate.now(PARIS));
    }

    /**
     * Same, `today` given (tests). In force (`enVigueur`, no DATE_VERSION window of its own): only the article
     * versions in force on `today`. The fonds `code_en_vigueur` / `TNC_en_vigueur` hold the texts in force with every
     * past version of their articles (MODIFIE, ABROGE…): without this filter, the oldest versions came first
     * (extracts sorted by date_debut) and the version in force could be left out of the 3 extracts.
     */
    static ObjectNode articleQuery(Spec s, ObjectMapper json, LocalDate today) {
        ObjectNode q = json.createObjectNode();
        q.put("from", (s.page() - 1) * s.pageSize());
        q.put("size", s.pageSize());
        q.put("track_total_hits", true);
        List<String> fields = articleFields(s);
        ObjectNode filters = filters(s, json);
        if (inForceOnly(s)) {
            ArrayNode f = (ArrayNode) filters.path("filter");
            f.add(range(json, "date_debut", null, today.toString()));
            ObjectNode fin = json.createObjectNode();
            fin.putObject("range").putObject("date_fin").put("gt", today.toString());
            f.add(fin);
        }
        ObjectNode query = fields.isEmpty() ? matchNone(json)
                : bool(champsQuery(s.champs(), s, fields, json), filters, json);
        q.set("query", query);
        ObjectNode collapse = q.putObject("collapse");
        collapse.put("field", "texte_cid");
        ObjectNode inner = collapse.putObject("inner_hits");
        inner.put("name", "articles");
        inner.put("size", EXTRACTS_PER_TEXT);
        inner.put("_source", false);
        inner.set("highlight", highlight(json));
        // chronological extracts, like the live API's sections
        inner.putArray("sort").addObject().put("date_debut", "asc");
        ObjectNode aggs = q.putObject("aggs");
        aggs.putObject("textes").putObject("terms").put("field", "texte_cid").put("size", FACET_TEXTS);
        aggs.putObject("etats").putObject("terms").put("field", "etat").put("size", 30);
        ArrayNode sort = q.putArray("sort");
        sort.addObject().put("_score", "desc");
        sort.addObject().put("id", "asc");
        return q;
    }

    /** Article versions in force today only: `enVigueur`, unless the request sets its own DATE_VERSION window. */
    static boolean inForceOnly(Spec s) {
        return s.enVigueur() && s.filtres().stream().noneMatch(f -> f.facette().equals("DATE_VERSION") && (f.start() != null || f.end() != null));
    }

    /** The _search body for legi_textes: texts whose own title/number matches (no matching article). */
    static ObjectNode texteQuery(Spec s, ObjectMapper json) {
        ObjectNode q = json.createObjectNode();
        q.put("from", 0);
        q.put("size", s.pageSize());
        q.set("query", bool(champsQuery(s.champs(), s, texteFields(s), json), filters(s, json), json));
        q.putObject("collapse").put("field", "cid");
        q.putObject("aggs").putObject("cids").putObject("terms").put("field", "cid").put("size", FACET_TEXTS);
        ArrayNode sort = q.putArray("sort");
        sort.addObject().put("_score", "desc");
        sort.addObject().put("id", "asc");
        return q;
    }

    /** typeChamp → article index fields. JURI-specific champs (VISA, NUM_AFFAIRE…) are not served here. */
    private static List<String> articleFields(Spec s) {
        List<String> out = new ArrayList<>();
        for (Champ c : s.champs()) {
            switch (c.typeChamp()) {
                case "ALL" -> out.addAll(List.of("contenu", "nota", "sections", "texte_titre"));
                case "TITLE" -> out.add("texte_titre");
                case "TABLE" -> out.add("sections");
                case "ARTICLE", "TEXTE" -> out.addAll(List.of("contenu", "nota"));
                case "NOTA", "ABSTRATS", "RESUMES" -> out.add("nota");
                case "NUM_ARTICLE", "NUM" -> out.add("num");
                case "NOR", "NUM_AFFAIRE", "ECLI", "VISA", "MOTIF", "DISPOSITIF", "ADVANCED_TEXTE_ID",
                        "NUM_DELIB", "NUM_DEC", "MINISTERE", "NOTICE", "VISA_NOTICE", "TRAVAUX_PREP",
                        "SIGNATURE", "TYPE_DECISION", "NUMERO_INTERNE", "NUM_LOI_DEF" -> {
                    // text-level or JURI champs: nothing in the article index (the text query may serve them)
                }
                default -> throw new IllegalArgumentException("Champ de recherche non servi : « " + c.typeChamp() + " ».");
            }
        }
        return out;
    }

    private static List<String> texteFields(Spec s) {
        List<String> out = new ArrayList<>();
        for (Champ c : s.champs()) {
            switch (c.typeChamp()) {
                case "ALL", "TITLE", "TEXTE" -> out.addAll(List.of("titre", "titrefull", "nota"));
                case "NUM" -> out.add("num");
                case "NOR" -> out.add("nor");
                case "NOTA", "ABSTRATS", "RESUMES" -> out.add("nota");
                default -> {
                }
            }
        }
        return out;
    }

    private static ObjectNode champsQuery(List<Champ> champs, Spec s, List<String> fields, ObjectMapper json) {
        ObjectNode bool = json.createObjectNode();
        ArrayNode must = bool.putArray("must");
        for (Champ c : champs) {
            ObjectNode cb = json.createObjectNode();
            ArrayNode clauses = "OU".equals(c.operateur()) ? cb.putArray("should") : cb.putArray("must");
            for (Critere cr : c.criteres()) {
                ObjectNode clause = critereQuery(cr, c.typeChamp(), fields, json);
                if (clause != null) {
                    clauses.add(clause);
                }
            }
            if ("OU".equals(c.operateur())) {
                cb.put("minimum_should_match", 1);
            }
            if (clauses.size() > 0) {
                must.add(wrapBool(cb, json));
            }
        }
        if (must.isEmpty()) {
            must.add(matchAll(json));
        }
        return wrapBool(bool, json);
    }

    private static ObjectNode critereQuery(Critere cr, String typeChamp, List<String> fields, ObjectMapper json) {
        if (!cr.sous().isEmpty()) {
            ObjectNode bool = json.createObjectNode();
            ArrayNode clauses = "OU".equals(cr.operateur()) ? bool.putArray("should") : bool.putArray("must");
            for (Critere sub : cr.sous()) {
                ObjectNode q = critereQuery(sub, typeChamp, fields, json);
                if (q != null) {
                    clauses.add(q);
                }
            }
            if ("OU".equals(cr.operateur())) {
                bool.put("minimum_should_match", 1);
            }
            return clauses.isEmpty() ? null : wrapBool(bool, json);
        }
        String valeur = cr.valeur();
        if (valeur.isEmpty()) {
            return null;
        }
        boolean number = typeChamp.equals("NUM_ARTICLE") || typeChamp.equals("NUM") || typeChamp.equals("NOR");
        if (number) {
            ObjectNode bool = json.createObjectNode();
            ArrayNode should = bool.putArray("should");
            for (String v : valeur.split("\\s+")) {
                should.add(json.createObjectNode().set("term", json.createObjectNode().put(fields.get(0), v)));
            }
            bool.put("minimum_should_match", 1);
            return wrapBool(bool, json);
        }
        boolean exact = cr.typeRecherche().equals("EXACTE");
        boolean aucun = cr.typeRecherche().equals("AUCUN_DES_MOTS");
        if (exact) {
            ObjectNode bool = json.createObjectNode();
            ArrayNode clauses = aucun ? bool.putArray("must_not") : bool.putArray("should");
            for (String f : fields) {
                ObjectNode mp = json.createObjectNode();
                mp.putObject("match_phrase").put(f + ".exact", valeur);
                clauses.add(mp);
            }
            if (!aucun) {
                bool.put("minimum_should_match", 1);   // one phrase match in any field is enough
            }
            return wrapBool(bool, json);
        }
        ObjectNode mm = json.createObjectNode();
        ObjectNode m = mm.putObject("multi_match");
        m.put("query", valeur);
        m.put("type", "best_fields");
        m.put("operator", cr.typeRecherche().equals("UN_DES_MOTS") ? "or" : "and");
        ArrayNode fs = m.putArray("fields");
        fields.forEach(fs::add);
        ObjectNode bool = json.createObjectNode();
        (aucun ? bool.putArray("must_not") : bool.putArray("must")).add(mm);
        return wrapBool(bool, json);
    }

    private static ObjectNode wrapBool(ObjectNode bool, ObjectMapper json) {
        ObjectNode w = json.createObjectNode();
        w.set("bool", bool);
        return w;
    }

    private static ObjectNode filters(Spec s, ObjectMapper json) {
        ObjectNode bool = json.createObjectNode();
        ArrayNode filter = bool.putArray("filter");
        List<String> branches = new ArrayList<>();
        boolean code = s.fond().startsWith("CODE");
        boolean loda = s.fond().startsWith("LODA");
        if (code || s.fond().equals("ALL")) {
            branches.add("code_en_vigueur");
            if (!s.enVigueur()) {
                branches.add("code_non_vigueur");
            }
        }
        if (loda || s.fond().equals("ALL")) {
            branches.add("TNC_en_vigueur");
            if (!s.enVigueur()) {
                branches.add("TNC_non_vigueur");
            }
        }
        if (branches.size() < 4) {
            ObjectNode terms = json.createObjectNode();
            ArrayNode vals = terms.putObject("terms").putArray("fond");
            branches.forEach(vals::add);
            filter.add(terms);
        }
        for (Filtre f : s.filtres()) {
            switch (f.facette()) {
                case "TEXT_NOM_CODE", "TITRE" -> {
                    ObjectNode b = json.createObjectNode();
                    ArrayNode should = b.putArray("should");
                    for (String v : f.valeurs()) {
                        should.add(json.createObjectNode().set("match_phrase",
                                json.createObjectNode().put("texte_titre.exact", v)));
                    }
                    b.put("minimum_should_match", 1);
                    filter.add(wrapBool(b, json));
                }
                case "ARTICLE_LEGAL_STATUS", "ETAT" -> {
                    ObjectNode terms = json.createObjectNode();
                    ArrayNode vals = terms.putObject("terms").putArray("etat");
                    f.valeurs().forEach(vals::add);
                    filter.add(terms);
                }
                case "DATE_VERSION", "DATE_SIGNATURE", "DATE_PUBLICATION", "DATE" -> {
                    if (f.start() == null && f.end() == null) {
                        break;
                    }
                    if (f.facette().equals("DATE_VERSION")) {
                        // versions overlapping the window
                        if (f.end() != null) {
                            filter.add(range(json, "date_debut", null, f.end()));
                        }
                        if (f.start() != null) {
                            filter.add(range(json, "date_fin", f.start(), null));
                        }
                    } else {
                        filter.add(range(json, "date_debut", f.start(), f.end()));
                    }
                }
                default -> {
                    // other facettes (TEXT_LEGAL_STATUS, NATURE…): not served as filters yet — ignored
                }
            }
        }
        return bool;
    }

    private static ObjectNode range(ObjectMapper json, String field, String gte, String lte) {
        ObjectNode r = json.createObjectNode();
        ObjectNode f = r.putObject("range").putObject(field);
        if (gte != null) {
            f.put("gte", gte);
        }
        if (lte != null) {
            f.put("lte", lte);
        }
        return r;
    }

    private static ObjectNode highlight(ObjectMapper json) {
        ObjectNode h = json.createObjectNode();
        h.put("fragment_size", EXCERPT_CHARS);
        h.put("number_of_fragments", 1);
        h.putArray("pre_tags").add("<mark>");
        h.putArray("post_tags").add("</mark>");
        ObjectNode fields = h.putObject("fields");
        fields.putObject("contenu");
        fields.putObject("nota");
        return h;
    }

    private static ObjectNode bool(ObjectNode query, ObjectNode filter, ObjectMapper json) {
        ObjectNode b = json.createObjectNode();
        b.set("must", query.path("bool").path("must"));
        if (filter.path("filter").size() > 0) {
            b.set("filter", filter.path("filter"));
        }
        return wrapBool(b, json);
    }

    private static ObjectNode matchAll(ObjectMapper json) {
        return json.createObjectNode().set("match_all", json.createObjectNode());
    }

    private static ObjectNode matchNone(ObjectMapper json) {
        return json.createObjectNode().set("match_none", json.createObjectNode());
    }

    // ------------------------------------------------------------------ execution

    /** POST /search: ES finds, Postgres structures, the answer follows PISTE (see class comment). */
    public ObjectNode search(ObjectNode request) {
        long started = System.currentTimeMillis();
        Spec spec = parse(request == null ? json.createObjectNode() : request, json);
        ObjectNode ar = esSearch(prefix + "_articles", articleQuery(spec, json));
        ObjectNode tr = spec.searchTextes() ? esSearch(prefix + "_textes", texteQuery(spec, json)) : null;

        // the texts of the facets (the page's texts are among them) and the articles of the extracts,
        // from Postgres
        Set<String> articleIds = new LinkedHashSet<>();
        forEachHit(ar, h -> {
            articleIds.add(h.path("_id").asString(""));
            innerHits(h).forEach(i -> articleIds.add(i.path("_id").asString("")));
        });
        Set<String> facetCids = new LinkedHashSet<>();
        buckets(ar, "textes").forEach(b -> facetCids.add(b.path("key").asString("")));
        if (tr != null) {
            buckets(tr, "cids").forEach(b -> facetCids.add(b.path("key").asString("")));
        }
        Map<String, Map<String, Object>> textes = textesByCid(facetCids);
        Map<String, Map<String, Object>> articles = articlesById(articleIds);
        Map<String, String> sectionTitles = sectionTitles(articles.values());
        long corpus = esCount(prefix + "_articles") + esCount(prefix + "_textes");

        ObjectNode out = assemble(spec, ar, tr, articles, textes, sectionTitles, corpus, json, contexte);
        out.put("executionTime", System.currentTimeMillis() - started);
        return out;
    }

    private ObjectNode esSearch(String index, ObjectNode body) {
        Request req = new Request("POST", "/" + index + "/_search");
        req.setJsonEntity(body.toString());
        return esCall(req);
    }

    private long esCount(String index) {
        return esCall(new Request("GET", "/" + index + "/_count")).path("count").asLong(0);
    }

    private ObjectNode esCall(Request req) {
        try {
            Response resp = es.performRequest(req);
            ObjectNode body = (ObjectNode) json.readTree(resp.getEntity().getContent());
            // Rest5Client hands error responses back without throwing: surface them, never read them as hits
            if (resp.getStatusCode() >= 400 || body.has("error")) {
                throw new IllegalStateException("Elasticsearch " + resp.getStatusCode() + " sur "
                        + req.getMethod() + " " + req.getEndpoint() + " : "
                        + body.path("error").path("reason").asString(body.toString()));
            }
            return body;
        } catch (IOException e) {
            throw new UncheckedIOException("Elasticsearch: " + req.getMethod() + " " + req.getEndpoint(), e);
        }
    }

    private Map<String, Map<String, Object>> articlesById(Set<String> ids) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT id, num, etat, date_debut, date_fin, contexte, texte_cid, bloc_textuel FROM article_courant WHERE id = ANY (?)",
                array(ids))) {
            out.put((String) r.get("id"), r);
        }
        return out;
    }

    private Map<String, Map<String, Object>> textesByCid(Set<String> cids) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        if (cids.isEmpty()) {
            return out;
        }
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT id, cid, titre, titrefull, nature, etat, num, nor, date_debut, date_fin FROM texte_courant WHERE cid = ANY (?)",
                array(cids))) {
            out.put((String) r.get("cid"), r);
        }
        return out;
    }

    private java.sql.Array array(java.util.Collection<String> values) {
        return jdbc.execute((java.sql.Connection c) -> c.createArrayOf("text", values.toArray()));
    }

    /**
     * The current title of every section the page's articles may sit in: their CONTEXTE lists the section
     * version ids, structure_item gives the chronicle cid, and the title is the one of its version in force
     * (the latest otherwise) — the live API shows the current section title, not the one at the article's date.
     */
    private Map<String, String> sectionTitles(java.util.Collection<Map<String, Object>> articleRows) {
        Set<String> ids = new LinkedHashSet<>();
        for (Map<String, Object> a : articleRows) {
            Object ctx = a.get("contexte");
            if (ctx == null) {
                continue;
            }
            for (JsonNode level : json.readTree(ctx.toString()).path("tm")) {
                for (JsonNode t : level) {
                    String id = t.path("id").asString("");
                    if (!id.isEmpty()) {
                        ids.add(id);
                    }
                }
            }
        }
        Map<String, String> out = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT DISTINCT ON (si.cid) si.cid, st.titre_ta
                FROM structure_item si JOIN section_ta st ON st.id = si.id AND st.courant
                WHERE si.kind = 'S' AND si.id = ANY (?)
                ORDER BY si.cid, (si.etat = 'VIGUEUR') DESC, si.debut DESC NULLS LAST""", array(ids))) {
            if (r.get("titre_ta") != null) {
                out.put((String) r.get("cid"), r.get("titre_ta").toString());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ response assembly (pure, tested)

    /**
     * The PISTE-shaped answer from the ES responses and the Postgres rows. Pure: everything it needs is in
     * its arguments (the section path comes from {@link Contexte} on the article's CONTEXTE).
     */
    static ObjectNode assemble(Spec spec, ObjectNode ar, ObjectNode tr,
            Map<String, Map<String, Object>> articles, Map<String, Map<String, Object>> textes,
            Map<String, String> sectionTitles, long corpus, ObjectMapper json, Contexte contexte) {
        // groups by text cid: article hits first (with their extracts), then text-only hits
        Map<String, Group> groups = new LinkedHashMap<>();
        forEachHit(ar, h -> {
            String cid = h.path("_source").path("texte_cid").asString("");
            Group g = groups.computeIfAbsent(cid, k -> new Group(h.path("_score").asDouble(0)));
            g.source = h.path("_source");
            g.totalArticles = Math.max(g.totalArticles, innerTotal(h));
            innerHits(h).forEach(i -> g.extracts.add(new Extract(i.path("_id").asString(""),
                    firstHighlight(i))));
        });
        if (tr != null) {
            forEachHit(tr, h -> {
                String cid = h.path("_source").path("cid").asString("");
                Group g = groups.computeIfAbsent(cid, k -> new Group(h.path("_score").asDouble(0)));
                if (g.source == null) {
                    g.source = h.path("_source");
                }
            });
        }
        List<Map.Entry<String, Group>> page = groups.entrySet().stream()
                .sorted(Comparator.comparingDouble((Map.Entry<String, Group> e) -> e.getValue().score).reversed())
                .limit(spec.pageSize())
                .toList();

        ObjectNode out = json.createObjectNode();
        ArrayNode results = out.putArray("results");
        for (Map.Entry<String, Group> e : page) {
            Map<String, Object> texte = textes.get(e.getKey());
            if (texte == null) {
                // the text row is not in Postgres (yet): the ES document still carries its title and nature
                texte = fallbackTexte(e.getKey(), e.getValue().source);
            }
            if (texte != null) {
                results.add(result(spec, e.getKey(), texte, e.getValue(), articles, sectionTitles, json, contexte));
            }
        }
        out.set("facets", facets(spec, ar, tr, textes, corpus, json));
        out.put("totalResultNumber", unionTextCount(ar, tr));
        // a code-name filter searches the articles of one specific text: PISTE switches to ARTICLE
        // pagination and counts the matching articles (recorded in search-code-num-civil.json)
        boolean articleMode = spec.filtres().stream().anyMatch(f -> f.facette().equals("TEXT_NOM_CODE"));
        out.put("totalArticleResultNumber", articleMode ? ar.path("hits").path("total").path("value").asLong(0) : 0);
        out.put("typePagination", articleMode ? "ARTICLE" : "DEFAUT");
        out.putNull("descriptionFusionHtml");
        return out;
    }

    private static final class Group {
        final double score;
        long totalArticles;
        final List<Extract> extracts = new ArrayList<>();
        JsonNode source;

        Group(double score) {
            this.score = score;
        }
    }

    private record Extract(String articleId, String highlight) {
    }

    /** What the ES document knows of its text when Postgres has no row for it (import in progress…). */
    private static Map<String, Object> fallbackTexte(String cid, JsonNode source) {
        if (source == null || source.isMissingNode()) {
            return null;
        }
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("cid", cid);
        t.put("id", source.path("id").asString(""));
        t.put("titre", source.path("titre").asString(source.path("texte_titre").asString("")));
        t.put("nature", source.path("nature").asString(source.path("texte_nature").asString("")));
        t.put("etat", source.path("etat").asString(null));
        t.put("num", source.path("num").asString(null));
        t.put("nor", source.path("nor").asString(null));
        t.put("date_debut", source.path("date_debut").asString(null));
        t.put("date_fin", source.path("date_fin").asString(null));
        return t;
    }

    private static ObjectNode result(Spec spec, String cid, Map<String, Object> texte, Group g,
            Map<String, Map<String, Object>> articles, Map<String, String> sectionTitles,
            ObjectMapper json, Contexte contexte) {
        String titre = str(texte.get("titre"));
        String nature = str(texte.get("nature"));
        String etat = str(texte.get("etat"));
        LocalDate texteDebut = date(texte.get("date_debut"));
        LocalDate texteFin = date(texte.get("date_fin"));

        ObjectNode r = json.createObjectNode();
        ArrayNode titles = r.putArray("titles");
        ArrayNode sections = json.createArrayNode();
        Map<String, ObjectNode> sectionNodes = new LinkedHashMap<>();
        List<String> extractDates = new ArrayList<>();
        int shown = 0;
        for (Extract ex : g.extracts) {
            Map<String, Object> a = articles.get(ex.articleId());
            if (a == null) {
                continue;
            }
            LocalDate debut = date(a.get("date_debut"));
            LocalDate fin = date(a.get("date_fin"));
            String versionDate = iso(fin != null && !END.equals(fin) ? fin : debut);
            if (versionDate != null) {
                extractDates.add(versionDate);
            }
            ObjectNode parent = parentSection(a, debut, contexte, json);
            // the section chronicle (cid), not the version id: versions of one section group together,
            // under the section's current title (the live API's shape)
            String sid = parent == null ? null : parent.path("cid").asString(parent.path("id").asString(null));
            String sectionTitle = sid == null ? null : sectionTitles.get(sid);
            if (sectionTitle == null && parent != null) {
                sectionTitle = parent.path("titre").asString("");
            }
            // one titles entry per extract: its section, carrying the text title (PISTE's shape)
            ObjectNode t = titles.addObject();
            t.put("id", sid);
            t.put("cid", sid);
            t.put("title", titre);
            t.putNull("legalStatus");
            t.putNull("startDate");
            t.putNull("endDate");
            t.putNull("nature");

            ObjectNode section = sid == null ? null : sectionNodes.get(sid);
            if (section == null) {
                section = sections.addObject();
                section.put("id", sid);
                section.put("title", sectionTitle == null ? null : markTerms(sectionTitle, spec.terms()));
                section.put("dateVersion", versionDate);
                section.putNull("legalStatus");
                section.putArray("extracts");
                if (sid != null) {
                    sectionNodes.put(sid, section);
                }
            }
            ObjectNode extract = ((ArrayNode) section.path("extracts")).addObject();
            extract.put("id", ex.articleId());
            extract.put("title", titre);
            extract.put("legalStatus", str(a.get("etat")));
            extract.put("dateVersion", versionDate);
            extract.put("dateDebut", iso(debut));
            extract.put("dateFin", iso(fin));
            extract.putNull("searchFieldName");
            extract.put("num", str(a.get("num")));
            String excerpt = ex.highlight() != null ? ex.highlight()
                    : Jsoup.parse(str(a.get("bloc_textuel"))).text();
            if (excerpt.length() > EXCERPT_CHARS && ex.highlight() == null) {
                excerpt = excerpt.substring(0, EXCERPT_CHARS);
            }
            extract.putArray("values").add("[...]" + excerpt + "[...]");
            extract.put("type", "articles");
            shown++;
        }

        // the text entry, last in titles (PISTE's shape); its id carries the current version's start date
        ObjectNode tt = titles.addObject();
        String texteId = str(texte.get("id"));
        tt.put("id", (texteId.isEmpty() ? cid : texteId) + (texteDebut == null ? "" : "_" + ID_DATE.format(texteDebut)));
        tt.put("cid", cid);
        tt.put("title", g.extracts.isEmpty() ? markTerms(titre, spec.terms()) : titre);
        tt.put("legalStatus", etat);
        tt.put("startDate", iso(texteDebut));
        tt.put("endDate", iso(texteFin));
        tt.put("nature", nature);

        if (g.extracts.isEmpty()) {
            // text-level match (title): a pseudo-section with the highlighted title as extract (PISTE: Visas)
            ObjectNode section = sections.addObject();
            section.putNull("id");
            section.putNull("title");
            section.putNull("dateVersion");
            section.putNull("legalStatus");
            ObjectNode extract = section.putArray("extracts").addObject();
            extract.putNull("id");
            extract.putNull("title");
            extract.putNull("legalStatus");
            extract.putNull("dateVersion");
            extract.putNull("dateDebut");
            extract.putNull("dateFin");
            extract.put("searchFieldName", "Titre");
            extract.putNull("num");
            extract.putArray("values").add("[...]" + markTerms(titre, spec.terms()) + "[...]");
            extract.putNull("type");
        }

        r.putNull("text");
        r.put("type", "data_text_arti");
        r.put("nature", nature);
        r.put("origin", "LEGI");
        r.put("etat", etat);
        r.putNull("solution");
        long more = Math.max(0, g.totalArticles - shown);
        r.put("moreArticlesCount", more);
        r.put("date", extractDates.isEmpty() ? null : extractDates.stream().max(String::compareTo).orElse(null));
        r.set("sections", sections);
        boolean loda = nature != null && !nature.equals("CODE");
        r.put("num", loda ? emptyToNull(str(texte.get("num"))) : null);
        r.putNull("jorfText");
        r.putNull("numParution");
        r.putNull("datePublication");
        r.putArray("dossiersLegislatifs");
        r.put("nor", loda ? emptyToNull(str(texte.get("nor"))) : null);
        r.putArray("motsCles");
        r.putArray("appellations");
        r.putNull("idAttachment");
        r.putNull("sizeAttachment");
        r.put("moreArticle", more > 0);
        r.putObject("additionalResult");
        r.putNull("raisonSociale");
        r.putNull("idcc");
        r.putNull("descriptionFusionHtml");
        r.putNull("dateSignature");
        r.putNull("dateDiffusion");
        r.putNull("reference");
        r.putArray("themes");
        r.put("conforme", false);
        r.putArray("resumePrincipal");
        r.putArray("autreResume");
        return r;
    }

    /** The innermost section of the article's CONTEXTE at its start date (the consult view's rule). */
    private static ObjectNode parentSection(Map<String, Object> a, LocalDate debut, Contexte contexte, ObjectMapper json) {
        Object ctx = a.get("contexte");
        if (ctx == null || contexte == null) {
            return null;
        }
        List<ObjectNode> tms = contexte.titresTM(json.readTree(ctx.toString()), debut, Contexte.ARTICLE, false);
        return tms.isEmpty() ? null : tms.getLast();
    }

    private static ArrayNode facets(Spec spec, ObjectNode ar, ObjectNode tr,
            Map<String, Map<String, Object>> textes, long corpus, ObjectMapper json) {
        boolean code = spec.fond().startsWith("CODE") || spec.fond().equals("ALL");
        boolean loda = spec.fond().startsWith("LODA") || spec.fond().equals("ALL");
        Map<String, Long> etats = new LinkedHashMap<>();
        buckets(ar, "etats").forEach(b -> etats.put(b.path("key").asString(""), b.path("doc_count").asLong()));
        Map<String, Long> parTitre = new LinkedHashMap<>();
        Map<String, Long> parEtat = new LinkedHashMap<>();
        Map<String, Long> parNature = new LinkedHashMap<>();
        Set<String> counted = new LinkedHashSet<>();
        java.util.function.Consumer<JsonNode> count = b -> {
            String cid = b.path("key").asString("");
            if (!counted.add(cid)) {
                return;
            }
            Map<String, Object> t = textes.get(cid);
            if (t == null) {
                return;
            }
            // text facets count distinct texts (one per cid), not their matching articles
            long n = 1;
            parTitre.merge(str(t.get("titre")), n, Long::sum);
            parEtat.merge(str(t.get("etat")), n, Long::sum);
            parNature.merge(str(t.get("nature")), n, Long::sum);
        };
        buckets(ar, "textes").forEach(count);
        if (tr != null) {
            buckets(tr, "cids").forEach(count);
        }
        ArrayNode out = json.createArrayNode();
        if (code) {
            out.add(facet(json, "TEXT_NOM_CODE", "textTitles.titreLong", parTitre, 0));
        }
        if (loda) {
            out.add(facet(json, "TEXT_LEGAL_STATUS", "textTitles.etat", zeroFilled(parEtat, LEGAL_STATUS), sum(parEtat)));
        }
        out.add(facet(json, "ARTICLE_LEGAL_STATUS", "articles.etat",
                zeroFilled(etats, spec.fond().startsWith("CODE") ? LEGAL_STATUS_CODE : LEGAL_STATUS), sum(etats)));
        if (!loda) {
            out.add(facet(json, "TEXT_LEGAL_STATUS", "textTitles.etat", zeroFilled(parEtat, LEGAL_STATUS), sum(parEtat)));
        }
        out.add(fondFacet(json, corpus));
        if (loda) {
            out.add(facet(json, "TEXT_NATURE", "textTitles.nature", zeroFilled(parNature, TEXT_NATURES), sum(parNature)));
        }
        return out;
    }

    private static ObjectNode facet(ObjectMapper json, String elem, String field, Map<String, Long> values, long total) {
        ObjectNode f = json.createObjectNode();
        f.put("facetElem", elem);
        f.put("field", field);
        ObjectNode vals = f.putObject("values");
        values.forEach(vals::put);
        f.putObject("childs");
        f.put("totalElement", total);
        return f;
    }

    private static ObjectNode fondFacet(ObjectMapper json, long corpus) {
        ObjectNode f = json.createObjectNode();
        f.put("facetElem", "FOND");
        f.put("field", "origine");
        ObjectNode vals = f.putObject("values");
        for (String fond : FONDS) {
            vals.put(fond, fond.equals("LEGI") ? corpus : 0);
        }
        f.putObject("childs");
        f.put("totalElement", 0);
        return f;
    }

    private static Map<String, Long> zeroFilled(Map<String, Long> counts, List<String> keys) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String k : keys) {
            out.put(k, counts.getOrDefault(k, 0L));
        }
        return out;
    }

    private static long sum(Map<String, Long> counts) {
        return counts.values().stream().mapToLong(Long::longValue).sum();
    }

    private static long unionTextCount(ObjectNode ar, ObjectNode tr) {
        Set<String> cids = new LinkedHashSet<>();
        buckets(ar, "textes").forEach(b -> cids.add(b.path("key").asString("")));
        if (tr != null) {
            buckets(tr, "cids").forEach(b -> cids.add(b.path("key").asString("")));
        }
        return cids.size();
    }

    // ------------------------------------------------------------------ highlighting (pure, tested)

    /**
     * Marks the query terms in a title the way ES highlights the extracts: whole words, case- and
     * accent-insensitive, a plural or derived form sharing the term's prefix is marked too (the French
     * stemmer does the same in the index).
     */
    static String markTerms(String text, List<String> terms) {
        if (text == null || text.isEmpty() || terms == null || terms.isEmpty()) {
            return text;
        }
        String folded = fold(text);
        List<int[]> ranges = new ArrayList<>();
        for (String term : terms) {
            String t = fold(term);
            if (t.length() < 3) {
                continue;
            }
            int from = 0;
            while (true) {
                int i = folded.indexOf(t, from);
                if (i < 0) {
                    break;
                }
                int end = i + t.length();
                boolean startOk = i == 0 || !Character.isLetterOrDigit(folded.charAt(i - 1));
                // a derived form sharing the prefix is marked too (divorce → divorces), like the index stemmer
                if (startOk) {
                    while (end < folded.length() && Character.isLetter(folded.charAt(end))) {
                        end++;
                    }
                    ranges.add(new int[] {i, end});
                }
                from = i + 1;
            }
        }
        if (ranges.isEmpty()) {
            return text;
        }
        ranges.sort(Comparator.comparingInt(a -> a[0]));
        StringBuilder sb = new StringBuilder();
        int pos = 0;
        int[] merged = null;
        for (int[] r : ranges) {
            if (merged != null && r[0] <= merged[1]) {
                merged[1] = Math.max(merged[1], r[1]);
                continue;
            }
            if (merged != null) {
                sb.append(text, pos, merged[0]).append("<mark>").append(text, merged[0], merged[1]).append("</mark>");
                pos = merged[1];
            }
            merged = r;
        }
        sb.append(text, pos, merged[0]).append("<mark>").append(text, merged[0], merged[1]).append("</mark>");
        sb.append(text, merged[1], text.length());
        return sb.toString();
    }

    private static String fold(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase();
    }

    // ------------------------------------------------------------------ small helpers

    private static void forEachHit(ObjectNode esResponse, java.util.function.Consumer<JsonNode> action) {
        if (esResponse == null) {
            return;
        }
        esResponse.path("hits").path("hits").forEach(action);
    }

    private static List<JsonNode> innerHits(JsonNode hit) {
        List<JsonNode> out = new ArrayList<>();
        hit.path("inner_hits").path("articles").path("hits").path("hits").forEach(out::add);
        return out;
    }

    private static long innerTotal(JsonNode hit) {
        return hit.path("inner_hits").path("articles").path("hits").path("total").path("value").asLong(0);
    }

    private static String firstHighlight(JsonNode innerHit) {
        for (String field : new String[] {"contenu", "nota"}) {
            JsonNode h = innerHit.path("highlight").path(field);
            if (h.isArray() && !h.isEmpty()) {
                return h.get(0).asString();
            }
        }
        return null;
    }

    private static List<JsonNode> buckets(ObjectNode esResponse, String agg) {
        List<JsonNode> out = new ArrayList<>();
        if (esResponse != null) {
            esResponse.path("aggregations").path(agg).path("buckets").forEach(out::add);
        }
        return out;
    }

    private static String str(Object v) {
        return v == null ? "" : v.toString();
    }

    private static String emptyToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    private static LocalDate date(Object v) {
        if (v instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        if (v instanceof LocalDate d) {
            return d;
        }
        if (v instanceof String s && s.length() == 10) {
            try {
                return LocalDate.parse(s);
            } catch (java.time.format.DateTimeParseException e) {
                return null;
            }
        }
        return null;
    }

    private static String iso(LocalDate d) {
        return d == null ? null : PISTE_DATE.format(d);
    }
}
