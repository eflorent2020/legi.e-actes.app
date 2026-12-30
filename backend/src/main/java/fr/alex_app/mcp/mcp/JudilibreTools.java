package fr.alex_app.mcp.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Outils MCP Judilibre du serveur : décisions de la Cour de cassation, des cours d'appel, des tribunaux
 * judiciaires et de commerce, servies par le proxy du backend vers l'API JUDILIBRE en production
 * ({@link JudilibreUpstream}). Mêmes paramètres et même mise en forme française que le plugin Obsidian
 * Alex (src/mcp/judilibre.ts) : le contrat est celui de la Cour de cassation (judilibre.json).
 */
@Component
public class JudilibreTools {

    public static final List<String> JURIDICTIONS = List.of("cc", "ca", "tj", "tcom");
    public static final List<String> OPERATEURS = List.of("and", "or", "exact");
    public static final List<String> TRIS = List.of("scorepub", "score", "date");
    public static final List<String> ORDRES = List.of("desc", "asc");
    /** Zones de la décision interrogeables (taxonomie « field ») ; visa = textes appliqués. */
    public static final List<String> ZONES = List.of("text", "visa", "summary", "themes", "motivations",
            "moyens", "dispositif", "expose", "introduction", "annexes");
    public static final List<String> TAXONOMIES = List.of("chamber", "type", "solution", "publication",
            "formation", "location", "jurisdiction", "theme", "field", "zones");

    /** Abréviations des juridictions (codes de la recherche) et des chambres de la Cour de cassation. */
    private static final Map<String, String> JURIDICTION_ABREGE = Map.of("cc", "Cass.", "ca", "CA",
            "tj", "TJ", "tcom", "T. com.");
    static final Map<String, String> CHAMBRE_ABREGE = Map.of("civ1", "1re civ.", "civ2", "2e civ.",
            "civ3", "3e civ.", "comm", "com.", "soc", "soc.", "cr", "crim.", "mi", "ch. mixte",
            "pl", "ass. plén.");

    private static final Pattern TJ_CODE = Pattern.compile("(?i)^tj[0-9a-z]+$");
    private static final Pattern ARTICLE_PREFIX = Pattern.compile("(?i)^(LO|[LRDA])\\.?\\s*(?=\\d)");

    private final ObjectMapper mapper;
    private final fr.alex_app.mcp.judilibre.JudilibreSource upstream;
    private final List<Tool> tools;

    /** @param upstream the API, or, in the application, the router of the configured mode (live, shadow, local) */
    public JudilibreTools(ObjectMapper mapper, fr.alex_app.mcp.judilibre.JudilibreSource upstream) {
        this.mapper = mapper;
        this.upstream = upstream;
        this.tools = List.of(rechercherTool(), citantArticleTool(), questionTool(), decisionTool(), taxonomieTool())
                .stream().map(this::withSource).toList();
    }

    /** The tool's text, followed by « Source : … » when the source is known (JUDILIBRE-importer.md §11). */
    private Tool withSource(Tool t) {
        return new Tool(t.name(), t.title(), t.description(), t.params(), args -> {
            String text = t.fn().run(args);
            String source = upstream == null ? null : upstream.lastSource();
            return source == null ? text : text + "\n\nSource : " + source + ".";
        });
    }

    public List<Tool> tools() {
        return tools;
    }

    // ------------------------------------------------------------------ paramètres (port de judilibre.ts)

    static Params searchParams(ObjectMapper mapper) {
        return new Params(mapper)
                .add("recherche", Params.Param.string("Mots recherchés, ou numéro de pourvoi (ex. « 13-11.789 »).").required())
                .add("juridiction", Params.Param.strings("cc : Cour de cassation (défaut) ; ca : cours d'appel ; tj : tribunaux judiciaires ; tcom : tribunaux de commerce.").oneOf(JURIDICTIONS))
                .add("chambre", Params.Param.strings("Chambres de la Cour de cassation : civ1, civ2, civ3, comm, soc, cr, mi (mixte), pl (plénière)… (judilibre_taxonomie id=chamber)."))
                .add("type", Params.Param.strings("Type de décision : arret, qpc, avis, ordonnance, saisie…"))
                .add("publication", Params.Param.strings("Niveau de publication : b (Bulletin), r (Rapport), l (Lettre de chambre), c (communiqué), n (non publié)."))
                .add("solution", Params.Param.strings("cassation, rejet, annulation, irrecevabilite, qpc, avis, non-lieu…"))
                .add("date_debut", Params.Param.string(null).date(true))
                .add("date_fin", Params.Param.string(null).date(true))
                .add("operateur", Params.Param.string("and (défaut) : tous les mots ; or : un des mots ; exact : expression exacte.").oneOf(OPERATEURS))
                .add("zone", Params.Param.strings("Zones interrogées (défaut : tout le texte). visa : textes appliqués ; summary : sommaire ; motivations ; moyens ; dispositif.").oneOf(ZONES))
                .add("tri", Params.Param.string("scorepub (défaut) : pertinence pondérée par la publication ; score ; date.").oneOf(TRIS))
                .add("ordre", Params.Param.string(null).oneOf(ORDRES))
                .add("page", Params.Param.integer("Page (à partir de 0).").between(0, 10000))
                .add("taille", Params.Param.integer("Résultats par page (défaut 10).").between(1, 50));
    }

    // ------------------------------------------------------------------ requêtes

    /** Paramètres d'un appel /search ; {@link #toQuery} les convertit en query amont. (fonction pure, testée) */
    record SearchQ(String recherche, List<String> juridiction, List<String> chambre, List<String> type,
            List<String> publication, List<String> solution, String dateDebut, String dateFin,
            String operateur, List<String> zone, String tri, String ordre, Integer page, Integer taille) {

        static SearchQ from(Map<String, Object> args) {
            return new SearchQ(Params.str(args, "recherche"), Params.list(args, "juridiction"),
                    Params.list(args, "chambre"), Params.list(args, "type"), Params.list(args, "publication"),
                    Params.list(args, "solution"), Params.str(args, "date_debut"), Params.str(args, "date_fin"),
                    Params.str(args, "operateur"), Params.list(args, "zone"), Params.str(args, "tri"),
                    Params.str(args, "ordre"), Params.intOrNull(args, "page"), Params.intOrNull(args, "taille"));
        }

        /** Query GET /search : Cour de cassation par défaut, scorepub desc, bornes appliquées. */
        Map<String, Object> toQuery() {
            Map<String, Object> q = new LinkedHashMap<>();
            q.put("query", recherche);
            q.put("jurisdiction", juridiction == null || juridiction.isEmpty() ? List.of("cc") : juridiction);
            q.put("chamber", chambre);
            q.put("type", type);
            q.put("publication", publication);
            q.put("solution", solution);
            q.put("date_start", dateDebut);
            q.put("date_end", dateFin);
            q.put("field", zone);
            q.put("operator", operateur == null ? "and" : operateur);
            q.put("sort", tri == null ? "scorepub" : tri);
            q.put("order", ordre == null ? "desc" : ordre);
            q.put("page", Params.clampInt(page, 0, 10000, 0));
            q.put("page_size", Params.clampInt(taille, 1, 50, 10));
            return q;
        }
    }

    /**
     * Expression d'un article telle qu'écrite dans les décisions : « L. 452-1 du code de la sécurité
     * sociale », « 1240 du code civil ». (fonction pure, testée)
     */
    static String articlePhrase(String num, String code) {
        String n = num.trim();
        Matcher m = ARTICLE_PREFIX.matcher(n);
        if (m.find()) {
            n = m.group(1).toUpperCase() + ". " + n.substring(m.end());
        }
        return n + " du " + code.trim().replaceFirst("(?i)^Code", "code");
    }

    // ------------------------------------------------------------------ mise en forme

    /** Siège d'une juridiction à partir de son code Judilibre : « ca_aix_provence » → « Aix-Provence ». (fonction pure, testée) */
    static String siege(String location) {
        if (TJ_CODE.matcher(location).matches()) {
            return ""; // tribunaux judiciaires : code sans nom (« tj69123 »)
        }
        String[] words = location.replaceFirst("^(ca|tj|tcom)_", "").split("_");
        StringBuilder out = new StringBuilder();
        for (String w : words) {
            if (out.length() > 0) {
                out.append('-');
            }
            out.append(w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
        }
        return out.toString();
    }

    /**
     * Référence courte : « Cass. soc., 2014-10-08, n° 13-11.789 » (codes de la recherche), ou « Cour de
     * cassation, Chambre sociale, … » (libellés résolus de /decision). (fonction pure, testée)
     */
    static String reference(JsonNode d) {
        String jurisdiction = d.path("jurisdiction").asString("");
        String chamber = d.path("chamber").asString("");
        String location = d.path("location").asString("");
        List<String> parts = new ArrayList<>();
        String abrege = JURIDICTION_ABREGE.get(jurisdiction);
        if (abrege != null) {
            String head = joinNonBlank(" ", abrege,
                    "cc".equals(jurisdiction) && !chamber.isEmpty()
                            ? CHAMBRE_ABREGE.getOrDefault(chamber, chamber) : "",
                    location.isEmpty() ? "" : siege(location));
            parts.add(head);
        } else if (!jurisdiction.isEmpty()) {
            parts.add(jurisdiction);
            if (chamber.matches(".*\\s.*")) {
                parts.add(chamber);
            }
            if (!location.isEmpty()) {
                parts.add(location);
            }
        }
        String date = d.path("decision_date").asString("");
        if (!date.isEmpty()) {
            parts.add(date);
        }
        String number = d.path("number").asString("");
        if (!number.isEmpty()) {
            parts.add("n° " + number);
        }
        return String.join(", ", parts);
    }

    /** Ligne « type · solution · formation · publication : … ». */
    private static String infoLine(JsonNode d, boolean withFormation) {
        List<String> pubs = new ArrayList<>();
        d.path("publication").forEach(p -> pubs.add(p.asString("")));
        return joinNonBlank(" · ",
                d.path("type").asString(""),
                d.path("solution").asString(""),
                withFormation ? d.path("formation").asString("") : "",
                pubs.isEmpty() ? "" : "publication : " + String.join(", ", pubs));
    }

    private static String idLine(JsonNode d) {
        String ecli = d.path("ecli").asString("");
        return "id : " + d.path("id").asString("") + (ecli.isEmpty() ? "" : " · " + ecli);
    }

    /**
     * URL publique de la décision sur le site de la Cour de cassation (Judilibre : aussi les cours d'appel et
     * tribunaux) ; vide sans identifiant, pas de lien inventé. Citée par l'assistant en lien markdown (INSTRUCTIONS).
     * (fonction pure, testée)
     */
    static String decisionUrl(JsonNode d) {
        String id = d.path("id").asString("");
        return id.isEmpty() ? "" : "https://www.courdecassation.fr/decision/" + id;
    }

    /** Un résultat de recherche : référence, identifiant, lien, sommaire, 3 extraits surlignés. (fonction pure, testée) */
    static List<String> formatResult(JsonNode d, int index) {
        List<String> out = new ArrayList<>();
        out.add("\n" + index + ". " + reference(d));
        out.add("   " + idLine(d));
        String url = decisionUrl(d);
        if (!url.isEmpty()) {
            out.add("   url : " + url);
        }
        String info = infoLine(d, false);
        if (!info.isEmpty()) {
            out.add("   " + info);
        }
        String summary = Texts.stripHtml(d.path("summary").asString(""));
        if (!summary.isEmpty()) {
            out.add("   Sommaire : " + summary.substring(0, Math.min(800, summary.length())));
        }
        List<String> hl = new ArrayList<>();
        d.path("highlights").path("text").forEach(h -> hl.add(Texts.highlight(h.asString(""))));
        if (!hl.isEmpty()) {
            out.add("   Extraits : " + String.join(" … ", hl.subList(0, Math.min(3, hl.size()))));
        }
        return out;
    }

    /** Résultats de /search en texte lisible. (fonction pure, testée) */
    static String formatSearch(JsonNode r) {
        List<JsonNode> results = new ArrayList<>();
        r.path("results").forEach(results::add);
        List<String> out = new ArrayList<>();
        String page = results.isEmpty() ? "" : " (page " + r.path("page").asInt(0) + ")";
        out.add(r.path("total").isNumber() ? r.path("total").asInt() + " décision(s) Judilibre" + page + "."
                : results.size() + " décision(s) Judilibre" + page + ".");
        for (int i = 0; i < results.size(); i++) {
            out.addAll(formatResult(results.get(i), i + 1));
        }
        JsonNode next = r.get("next_page");
        if (next != null && !next.isNull() && !next.asString("").isEmpty()) {
            out.add("\nPage suivante : page=" + (r.path("page").asInt(0) + 1) + ".");
        }
        return String.join("\n", out);
    }

    /** Décision complète (/decision) en texte lisible. (fonction pure, testée) */
    static String formatDecision(JsonNode d) {
        List<String> out = new ArrayList<>();
        out.add(reference(d));
        out.add(idLine(d));
        String url = decisionUrl(d);
        if (!url.isEmpty()) {
            out.add("url : " + url);
        }
        String info = infoLine(d, true);
        if (!info.isEmpty()) {
            out.add(info);
        }
        String summary = Texts.stripHtml(d.path("summary").asString(""));
        if (!summary.isEmpty()) {
            out.add("\nSommaire : " + summary);
        }
        List<String> themes = new ArrayList<>();
        d.path("themes").forEach(t -> themes.add(Texts.stripHtml(t.asString(""))));
        if (!themes.isEmpty()) {
            out.add("Thèmes : " + String.join(" ; ", themes));
        }
        // le visa contient des liens HTML vers Légifrance (réponse réelle : test/resources/judilibre-decision.json)
        List<String> visa = new ArrayList<>();
        for (JsonNode v : d.path("visa")) {
            String s = Texts.stripHtml(v.isString() ? v.asString("") : v.path("title").asString(""));
            if (!s.isEmpty()) {
                visa.add(s);
            }
        }
        if (!visa.isEmpty()) {
            out.add("Visa : " + String.join(" ; ", visa));
        }
        out.add("");
        String text = Texts.stripHtml(d.path("text").asString(""));
        out.add(text.isEmpty() ? "(texte non disponible)" : text);
        return String.join("\n", out);
    }

    /** Taxonomie en liste « clé : libellé ». (fonction pure, testée) */
    String formatTaxonomy(String id, JsonNode r) {
        JsonNode res = r == null ? null : (r.has("result") ? r.path("result") : r);
        if (res != null && res.isObject()) {
            List<String> lines = new ArrayList<>();
            res.propertyNames().forEach(k -> lines.add("- " + k + " : " + res.get(k).asString(res.get(k).toString())));
            return "Taxonomie « " + id + " » :\n" + String.join("\n", lines);
        }
        return "Taxonomie « " + id + " » :\n" + (res == null ? "null" : res.toPrettyString());
    }

    private static String joinNonBlank(String sep, String... parts) {
        return String.join(sep, List.of(parts).stream().filter(p -> !p.isEmpty()).toList());
    }

    // ------------------------------------------------------------------ outils

    private Tool rechercherTool() {
        return new Tool("judilibre_rechercher", "Judilibre : rechercher des décisions",
                "Recherche de décisions de justice judiciaires dans Judilibre (Cour de cassation par défaut ; "
                + "cours d'appel, tribunaux judiciaires et de commerce sur demande). Renvoie la référence "
                + "(juridiction, date, numéro), l'identifiant, le sommaire et des extraits. Lire ensuite la "
                + "décision avec judilibre_decision. Les valeurs possibles des filtres sont données par "
                + "judilibre_taxonomie.",
                searchParams(mapper),
                args -> formatSearch(upstream.get("/search", SearchQ.from(args).toQuery())));
    }

    private Tool citantArticleTool() {
        Params params = new Params(mapper)
                .add("article", Params.Param.string("Numéro de l'article : 1240, L. 452-1, R. 4624-42…").required())
                .add("code", Params.Param.string("Nom du code, ex. « Code civil », « Code du travail ».").required())
                .add("chambre", Params.Param.strings("Chambres (civ1, civ2, civ3, comm, soc, cr…)."))
                .add("publication", Params.Param.strings("b : publiées au Bulletin seulement."))
                .add("date_debut", Params.Param.string(null).date(true))
                .add("page", Params.Param.integer(null).between(0, 10000))
                .add("taille", Params.Param.integer("Résultats (défaut 10).").between(1, 50));
        return new Tool("judilibre_citant_article", "Judilibre : décisions au visa d'un article",
                "Décisions de la Cour de cassation rendues au visa d'un article (zone « textes appliqués »), "
                + "les plus récentes d'abord : interprétation actuelle d'un texte, jurisprudence contraire ou "
                + "plus récente à opposer. Exemple : article=« L. 452-1 », code=« Code de la sécurité "
                + "sociale », publication=[« b »].",
                params,
                args -> {
                    String phrase = articlePhrase(Params.str(args, "article"), Params.str(args, "code"));
                    SearchQ q = new SearchQ(phrase, null, Params.list(args, "chambre"), null,
                            Params.list(args, "publication"), null, Params.str(args, "date_debut"), null,
                            "exact", List.of("visa"), "date", "desc",
                            Params.intOrNull(args, "page"), Params.intOrNull(args, "taille"));
                    return "Décisions de la Cour de cassation rendues au visa de « " + phrase
                            + " » (les plus récentes d'abord).\n"
                            + formatSearch(upstream.get("/search", q.toQuery()));
                });
    }

    private Tool questionTool() {
        Params params = new Params(mapper)
                .add("question", Params.Param.string("Question de droit en mots-clés (notions, pas de noms).").required())
                .add("chambre", Params.Param.strings("Chambres (civ1, civ2, civ3, comm, soc, cr…)."))
                .add("date_debut", Params.Param.string(null).date(true))
                .add("taille", Params.Param.integer("Décisions par liste (défaut 5).").between(1, 20));
        return new Tool("jurisprudence_question", "Jurisprudence sur une question de droit",
                "Sur une question de droit (pas les faits d'une affaire), les décisions publiées au Bulletin "
                + "les plus pertinentes ET les plus récentes de la Cour de cassation, pour apprécier un "
                + "moyen : solution établie, évolution, revirement, jurisprudence contraire. Exemple : question=« faute inexcusable rechute indemnisation », chambre=[« civ2 »].",
                params,
                args -> {
                    int taille = Params.clampInt(args.get("taille"), 1, 20, 5);
                    SearchQ base = new SearchQ(Params.str(args, "question"), null, Params.list(args, "chambre"),
                            null, null, null, Params.str(args, "date_debut"), null, null, null, null, null,
                            0, taille);
                    JsonNode pertinentes = upstream.get("/search",
                            with(base, s -> s.publication(List.of("b")).tri("scorepub")).toQuery());
                    JsonNode recentes = upstream.get("/search",
                            with(base, s -> s.tri("date")).toQuery());
                    Set<String> seen = new java.util.HashSet<>();
                    pertinentes.path("results").forEach(x -> seen.add(x.path("id").asString("")));
                    List<JsonNode> nouvelles = new ArrayList<>();
                    recentes.path("results").forEach(x -> {
                        if (!seen.contains(x.path("id").asString(""))) {
                            nouvelles.add(x);
                        }
                    });
                    List<JsonNode> publiees = new ArrayList<>();
                    pertinentes.path("results").forEach(publiees::add);
                    java.util.function.BiFunction<String, List<JsonNode>, String> block = (title, list) ->
                            "## " + title + "\n"
                            + (list.isEmpty() ? "(aucune)"
                                    : String.join("\n", java.util.stream.IntStream.range(0, list.size())
                                            .mapToObj(i -> String.join("\n", formatResult(list.get(i), i + 1)))
                                            .toList()));
                    return String.join("\n\n",
                            "Jurisprudence de la Cour de cassation sur : « " + Params.str(args, "question") + " ».",
                            block.apply("Décisions publiées au Bulletin les plus pertinentes ("
                                    + pertinentes.path("total").asInt(0) + " au total)", publiees),
                            block.apply("Décisions les plus récentes (publiées ou non), hors doublons", nouvelles),
                            "Lire une décision : judilibre_decision. Vérifier qu'une solution ancienne n'a pas "
                            + "été abandonnée : comparer avec les plus récentes.");
                });
    }

    /** Copie d'un SearchQ modifiée (le record est un peu long à reconstruire à chaque variante). */
    private static SearchQ with(SearchQ q, java.util.function.Consumer<SearchQBuilder> mutate) {
        SearchQBuilder b = new SearchQBuilder(q);
        mutate.accept(b);
        return b.build();
    }

    /** Constructeur mutable interne pour les variantes de recherche (tri, publication). */
    static final class SearchQBuilder {

        private String recherche;
        private List<String> juridiction;
        private List<String> chambre;
        private List<String> type;
        private List<String> publication;
        private List<String> solution;
        private String dateDebut;
        private String dateFin;
        private String operateur;
        private List<String> zone;
        private String tri;
        private String ordre;
        private Integer page;
        private Integer taille;

        SearchQBuilder(SearchQ q) {
            recherche = q.recherche();
            juridiction = q.juridiction();
            chambre = q.chambre();
            type = q.type();
            publication = q.publication();
            solution = q.solution();
            dateDebut = q.dateDebut();
            dateFin = q.dateFin();
            operateur = q.operateur();
            zone = q.zone();
            tri = q.tri();
            ordre = q.ordre();
            page = q.page();
            taille = q.taille();
        }

        SearchQBuilder publication(List<String> v) {
            publication = v;
            return this;
        }

        SearchQBuilder tri(String v) {
            tri = v;
            return this;
        }

        SearchQ build() {
            return new SearchQ(recherche, juridiction, chambre, type, publication, solution, dateDebut,
                    dateFin, operateur, zone, tri, ordre, page, taille);
        }
    }

    private Tool decisionTool() {
        Params params = new Params(mapper)
                .add("id", Params.Param.string("Identifiant Judilibre, ex. 6079c56a9ba5988459c57490.").required())
                .add("debut", Params.Param.integer("Position de début (caractères) pour lire la suite.").between(0, Integer.MAX_VALUE));
        return new Tool("judilibre_decision", "Judilibre : lire une décision",
                "Texte intégral (pseudonymisé) d'une décision Judilibre par son identifiant (champ « id » "
                + "des résultats de judilibre_rechercher, 24 caractères hexadécimaux), avec sommaire, thèmes "
                + "et textes visés. Les décisions longues sont renvoyées par tranches : rappeler avec "
                + "« debut » pour la suite.",
                params,
                args -> {
                    String id = Params.str(args, "id");
                    if (!id.matches("(?i)[0-9a-f]{24}")) {
                        throw new IllegalArgumentException("Identifiant Judilibre invalide : « " + id
                                + " » (24 caractères hexadécimaux, champ « id » des résultats de recherche).");
                    }
                    JsonNode d = upstream.get("/decision", Map.of("id", id, "resolve_references", "true"));
                    return Texts.chunk(formatDecision(d), Params.clampInt(args.get("debut"), 0, Integer.MAX_VALUE, 0));
                });
    }

    private Tool taxonomieTool() {
        Params params = new Params(mapper)
                .add("id", Params.Param.string("Nom de la taxonomie.").required().oneOf(TAXONOMIES))
                .add("contexte", Params.Param.string("Juridiction pour laquelle lister les valeurs (défaut cc).").oneOf(JURIDICTIONS));
        return new Tool("judilibre_taxonomie", "Judilibre : valeurs des filtres",
                "Valeurs possibles d'un filtre de judilibre_rechercher, avec leur libellé : chamber, type, "
                + "solution, publication, formation, location (sièges des cours d'appel et tribunaux), "
                + "jurisdiction, theme.",
                params,
                args -> {
                    String id = Params.str(args, "id");
                    Map<String, Object> q = new LinkedHashMap<>();
                    q.put("id", id);
                    q.put("context_value", Params.str(args, "contexte"));
                    return formatTaxonomy(id, upstream.get("/taxonomy", q));
                });
    }
}
