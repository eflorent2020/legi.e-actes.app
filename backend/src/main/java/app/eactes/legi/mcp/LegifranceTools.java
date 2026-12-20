package app.eactes.legi.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import app.eactes.legi.consult.ArticleService;
import app.eactes.legi.consult.TextService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Outil MCP Légifrance du serveur : consultation des documents par identifiant, servie par les mêmes
 * services que l'API ({@link ArticleService}, {@link TextService} — données ouvertes DILA), et recherche
 * (déclarée, en attente de POST /legifrance/search côté backend). Mêmes schémas de paramètres que
 * l'API PISTE « Légifrance » (le contrat que sert ce backend), même mise en forme française des réponses
 * que le plugin Obsidian e-actes (src/mcp/legifrance.ts).
 */
@Component
public class LegifranceTools {

    /** Fonds documentaires de /search (contrat Légifrance). */
    public static final List<String> FONDS = List.of("ALL", "CODE_ETAT", "CODE_DATE", "LODA_ETAT", "LODA_DATE",
            "JORF", "JURI", "CETAT", "JUFI", "CONSTIT", "KALI", "CNIL", "CIRC", "ACCO");
    public static final List<String> CHAMPS = List.of("ALL", "TITLE", "TABLE", "NUM_ARTICLE", "ARTICLE",
            "TEXTE", "NUM", "NOR", "NUM_AFFAIRE", "ABSTRATS", "RESUMES", "VISA", "MOTIF", "DISPOSITIF");
    public static final List<String> TYPES_RECHERCHE = List.of("TOUS_LES_MOTS_DANS_UN_CHAMP", "UN_DES_MOTS",
            "EXACTE", "AUCUN_DES_MOTS");

    /** Message rendu quand une opération Légifrance n'est pas encore servie (le backend répondrait 501). */
    static final String NOT_IMPLEMENTED =
            "Légifrance : opération non implémentée sur ce serveur (501). Elle fait partie du contrat servi "
            + "mais n'est pas encore disponible ici : ne pas réessayer — les codes et lois se consultent par "
            + "identifiant (legifrance_consulter) et la jurisprudence se cherche avec judilibre_rechercher.";

    /** Ce que sait faire une route de consultation. */
    enum Kind {
        ARTICLE, PART, SECTION, NOT_SERVED
    }

    /** Route de consultation selon le préfixe de l'identifiant. (fonction pure, testée) */
    record Route(Kind kind, String label) {
    }

    private static final Map<String, Route> CONSULT_ROUTES = consultRoutes();

    private static Map<String, Route> consultRoutes() {
        Map<String, Route> m = new LinkedHashMap<>();
        m.put("LEGIARTI", new Route(Kind.ARTICLE, "article de code"));
        m.put("LEGISCTA", new Route(Kind.SECTION, "section de code (titre ou chapitre)"));
        m.put("LEGITEXT", new Route(Kind.PART, "texte (code, loi ou décret)"));
        m.put("JURITEXT", new Route(Kind.NOT_SERVED, "décision judiciaire (JURI)"));
        m.put("CETATEXT", new Route(Kind.NOT_SERVED, "décision du Conseil d'État"));
        m.put("CONSTIT", new Route(Kind.NOT_SERVED, "décision du Conseil constitutionnel"));
        m.put("CONSEIL", new Route(Kind.NOT_SERVED, "décision constitutionnelle"));
        m.put("JUFITEXT", new Route(Kind.NOT_SERVED, "jurisprudence judiciaire"));
        m.put("CNILTEXT", new Route(Kind.NOT_SERVED, "délibération CNIL"));
        m.put("KALITEXT", new Route(Kind.NOT_SERVED, "convention collective"));
        m.put("KALIARTI", new Route(Kind.NOT_SERVED, "article de convention collective"));
        m.put("ACCOTEXT", new Route(Kind.NOT_SERVED, "accord collectif"));
        m.put("JORFTEXT", new Route(Kind.NOT_SERVED, "page du JORF"));
        m.put("JORFARTI", new Route(Kind.NOT_SERVED, "article publié au JORF"));
        return Map.copyOf(m);
    }

    /**
     * Route selon le préfixe de l'identifiant, suffixe « _date » retiré. Erreurs lisibles par l'assistant.
     * (fonction pure, testée)
     */
    static Route consultRoute(String rawId) {
        String id = rawId.trim().split("_")[0];
        if (!id.matches("[A-Z]{4,}\\d+")) {
            throw new IllegalArgumentException("Identifiant Légifrance invalide : « " + rawId
                    + " » (ex. LEGIARTI000032041571, LEGITEXT000006070721, JURITEXT000046214330).");
        }
        Route route = CONSULT_ROUTES.get(id.replaceAll("\\d+$", ""));
        if (route == null) {
            throw new IllegalArgumentException("Type d'identifiant non pris en charge : "
                    + id.replaceAll("\\d+$", "") + ".");
        }
        return route;
    }

    /** L'identifiant sans suffixe de version (« LEGITEXT000006070721_01-01-2020 » → « LEGITEXT000006070721 »). */
    static String cleanId(String rawId) {
        return rawId.trim().split("_")[0];
    }

    // ------------------------------------------------------------------ mise en forme (port de legifrance.ts)

    /** Réponse de consultation, quelle que soit la route ({article} ou arbre de texte). (fonction pure, testée) */
    static String formatConsult(JsonNode r) {
        JsonNode article = r.get("article");
        if (article != null && article.isObject()) {
            return formatArticle(article);
        }
        JsonNode text = r.get("text");
        if (text != null && text.isObject()) {
            if (text.path("title").asString(text.path("titre").asString("")).isBlank()
                    && !r.path("title").asString("").isBlank()) {
                ((ObjectNode) text).put("title", r.path("title").asString(""));
            }
            return formatTree(text);
        }
        return formatTree(r);
    }

    /** Article (/consult/getArticle). (fonction pure, testée) */
    static String formatArticle(JsonNode a) {
        String num = a.path("num").asString("");
        String titre = null;
        for (JsonNode t : a.path("textTitles")) {
            String x = t.path("titre").asString(t.path("title").asString(""));
            if (!x.isBlank()) {
                titre = x;
                break;
            }
        }
        List<String> parts = new ArrayList<>();
        parts.add(("Article " + num).trim());
        if (titre != null) {
            parts.add(titre);
        }
        String etat = a.path("etat").asString("");
        if (!etat.isBlank()) {
            parts.add(etat);
        }
        String vigueur = vigueur(a);
        if (!vigueur.isBlank()) {
            parts.add(vigueur);
        }
        String head = String.join(" — ", parts);
        String cid = a.path("cid").asString("");
        return head + "\nid : " + a.path("id").asString("") + (cid.isEmpty() ? "" : " (cid " + cid + ")")
                + "\n\n" + Texts.stripHtml(firstText(a, "texteHtml", "texte"));
    }

    /** « en vigueur du AAAA-MM-JJ[ au AAAA-MM-JJ] » (les dates 2999 = ouvert). */
    private static String vigueur(JsonNode a) {
        JsonNode debut = a.get("dateDebut");
        if (debut == null || debut.isNull() || debut.isMissingNode()) {
            return "";
        }
        String d = Texts.fmtDate(debut);
        JsonNode fin = a.get("dateFin");
        String f = Texts.fmtDate(fin);
        String finStr = fin != null && !fin.isNull() && !f.isEmpty() && !f.startsWith("2999") ? " au " + f : "";
        return "en vigueur du " + d + finStr;
    }

    private static final List<String> TREE_FIELDS = List.of("id", "cid", "nature", "etat", "num",
            "numeroAffaire", "juridiction", "formation", "solution", "dateTexte", "dateDecision");

    /** Texte, section de code ou décision : arborescence (titres en ##, ###…). (fonction pure, testée) */
    static String formatTree(JsonNode d) {
        List<String> out = new ArrayList<>();
        String title = d.path("title").asString(d.path("titre").asString(""));
        if (!title.isBlank()) {
            out.add(Texts.stripHtml(title));
        }
        for (String k : TREE_FIELDS) {
            JsonNode v = d.get(k);
            if (v == null || v.isNull() || v.isMissingNode()) {
                continue;
            }
            String s = v.isNumber() ? Texts.fmtDate(v) : v.asString("");
            if (!s.isBlank()) {
                out.add(k + " : " + s);
            }
        }
        String body = firstText(d, "texteHtml", "texte");
        if (!body.isEmpty()) {
            out.add("");
            out.add(Texts.stripHtml(body));
        }
        for (JsonNode s : d.path("sections")) {
            sectionLines(s, 1, out);
        }
        for (JsonNode a : d.path("articles")) {
            articleLines(a, out);
        }
        return String.join("\n", out).trim();
    }

    private static void sectionLines(JsonNode s, int depth, List<String> out) {
        String title = s.path("title").asString(s.path("titre").asString(""));
        if (!title.isBlank()) {
            out.add("\n" + "#".repeat(Math.min(6, depth + 1)) + " " + Texts.stripHtml(title));
        }
        for (JsonNode a : s.path("articles")) {
            articleLines(a, out);
        }
        for (JsonNode sub : s.path("sections")) {
            sectionLines(sub, depth + 1, out);
        }
    }

    private static void articleLines(JsonNode a, List<String> out) {
        String etat = a.path("etat").asString("");
        String text = firstText(a, "content", "texteHtml", "texte");
        out.add("\nArticle " + a.path("num").asString("") + (etat.isEmpty() || "VIGUEUR".equals(etat) ? "" : " (" + etat + ")")
                + " — " + a.path("id").asString(""));
        if (!text.isEmpty()) {
            out.add(Texts.stripHtml(text));
        }
    }

    /** Première de ces clés qui porte un texte non vide ("" sinon). */
    private static String firstText(JsonNode n, String... keys) {
        for (String k : keys) {
            JsonNode v = n.get(k);
            if (v != null && v.isString()) {
                String s = v.asString("");
                if (!s.isEmpty()) {
                    return s;
                }
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ paramètres et outils

    private final ObjectMapper mapper;
    private final ArticleService articles;
    private final TextService texts;
    private final SectionIndex sections;
    private final List<Tool> tools;

    LegifranceTools(ObjectMapper mapper, ArticleService articles, TextService texts, SectionIndex sections) {
        this.mapper = mapper;
        this.articles = articles;
        this.texts = texts;
        this.sections = sections;
        this.tools = List.of(rechercherTool(), consulterTool());
    }

    public List<Tool> tools() {
        return tools;
    }

    static Params searchParams(ObjectMapper mapper) {
        return new Params(mapper)
                .add("recherche", Params.Param.string("Mots recherchés, ou numéro d'article avec champ=NUM_ARTICLE.").required())
                .add("fond", Params.Param.string("Fonds documentaire (défaut ALL). CODE_ETAT : codes en vigueur ; LODA_ETAT : lois et décrets ; JORF : Journal officiel ; JURI : jurisprudence judiciaire ; CETAT : administrative ; CONSTIT ; KALI : conventions collectives ; CNIL ; CIRC : circulaires.").oneOf(FONDS))
                .add("champ", Params.Param.string("Champ interrogé (défaut ALL). NUM_ARTICLE : numéro d'article ; TITLE : titre ; NUM_AFFAIRE : numéro d'affaire.").oneOf(CHAMPS))
                .add("type_recherche", Params.Param.string("Défaut TOUS_LES_MOTS_DANS_UN_CHAMP ; EXACTE : expression exacte.").oneOf(TYPES_RECHERCHE))
                .add("code", Params.Param.string("Nom exact du code (fonds CODE_ETAT ou CODE_DATE), ex. « Code civil », « Code du travail », « Code de procédure civile »."))
                .add("date_debut", Params.Param.string(null).date(true))
                .add("date_fin", Params.Param.string(null).date(true))
                .add("en_vigueur", Params.Param.bool("Textes en vigueur seulement (défaut true ; codes, lois, JORF)."))
                .add("page", Params.Param.integer("Page (à partir de 1).").between(1, 10000))
                .add("taille", Params.Param.integer("Résultats par page (défaut 10).").between(1, 50));
    }

    static Params consultParams(ObjectMapper mapper) {
        return new Params(mapper)
                .add("id", Params.Param.string("Identifiant Légifrance, ex. LEGIARTI000032041571.").required())
                .add("date", Params.Param.string("Version du texte à cette date (défaut : aujourd'hui ; codes et lois).").date(true))
                .add("debut", Params.Param.integer("Position de début (caractères) pour lire la suite d'un texte tronqué.").between(0, Integer.MAX_VALUE));
    }

    private Tool rechercherTool() {
        return new Tool("legifrance_rechercher", "Légifrance : rechercher",
                "Recherche dans Légifrance (textes et jurisprudence publique). Renvoie les titres, identifiants "
                + "et extraits. Exemples : article d'un code (fond=CODE_ETAT, code=\"Code civil\", "
                + "champ=NUM_ARTICLE, recherche=\"1240\") ; notion dans un code (fond=CODE_ETAT, "
                + "code=\"Code de procédure civile\", recherche=\"délai d'appel\") ; loi ou décret (fond=LODA_ETAT) ; "
                + "Conseil d'État (fond=CETAT) ; Conseil constitutionnel (fond=CONSTIT) ; convention collective "
                + "(fond=KALI). Pour la Cour de cassation, préférer judilibre_rechercher. Consulter ensuite le "
                + "texte complet avec legifrance_consulter. (La recherche n'est pas encore servie par ce "
                + "serveur : l'outil répond 501 tant que l'opération n'est pas implémentée — consulter alors "
                + "les codes et lois par identifiant.)",
                searchParams(mapper),
                args -> {
                    throw new ToolError(NOT_IMPLEMENTED);
                });
    }

    private Tool consulterTool() {
        return new Tool("legifrance_consulter", "Légifrance : consulter un document",
                "Texte complet d'un document Légifrance par son identifiant : article (LEGIARTI…), section de "
                + "code (LEGISCTA…), code ou loi entière (LEGITEXT…, très long : préférer l'article ou la "
                + "section). Sur ce serveur, les codes et lois sont servis des données ouvertes DILA, avec "
                + "leurs versions datées ; les autres documents (décisions JURITEXT…/CETATEXT…, JORF, "
                + "conventions collectives KALI…) ne sont pas encore disponibles (501). Les textes longs sont "
                + "renvoyés par tranches : rappeler avec « debut » pour la suite.",
                consultParams(mapper),
                args -> {
                    String rawId = Params.str(args, "id");
                    Route route = consultRoute(rawId);
                    if (route.kind() == Kind.NOT_SERVED) {
                        throw new ToolError(NOT_IMPLEMENTED + " (il s'agit d'un " + route.label() + ", "
                                + "non encore servi par ce serveur)");
                    }
                    String id = cleanId(rawId);
                    int debut = Params.clampInt(args.get("debut"), 0, Integer.MAX_VALUE, 0);
                    String date = Params.str(args, "date") == null ? Texts.todayIso() : Params.str(args, "date");
                    if (route.kind() == Kind.SECTION) {
                        // le backend sert les sections par code(texte, date, sctCid) : on résout le texte porteur
                        List<String> parents = sections.parentTexteCid(id);
                        if (parents.isEmpty()) {
                            throw new ToolError("Légifrance : section introuvable : « " + id + " ».");
                        }
                        JsonNode section = texts.code(parents.get(0), date, id);
                        if (section == null) {
                            throw new ToolError("Légifrance : texte porteur introuvable pour la section « " + id + " ».");
                        }
                        return Texts.chunk(formatTree(section), debut);
                    }
                    JsonNode resp = route.kind() == Kind.ARTICLE
                            ? articles.getArticle(id)
                            : texts.legiPart(id, date);
                    if (route.kind() == Kind.ARTICLE) {
                        JsonNode article = resp == null ? null : resp.get("article");
                        if (article == null || article.isNull() || !article.isObject()) {
                            throw new ToolError("Légifrance : article introuvable : « " + id
                                    + " » (les codes et lois en vigueur et passés sont servis par ce serveur — "
                                    + "vérifiez l'identifiant).");
                        }
                        return Texts.chunk(formatArticle(article), debut);
                    }
                    if (resp == null) {
                        throw new ToolError("Légifrance : texte introuvable : « " + id
                                + " » (identifiant inconnu de ce serveur, ou document non encore servi — "
                                + "les codes et lois ouverts DILA y sont disponibles).");
                    }
                    return Texts.chunk(formatTree(resp), debut);
                });
    }

}
