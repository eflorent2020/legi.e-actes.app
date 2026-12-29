package fr.alex_app.mcp.judilibre.local;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Translation of a JUDILIBRE {@code /search} request into an Elasticsearch query on {@code <prefix>_judilibre}
 * (docs/JUDILIBRE-importer.md §6), modelled on the query JUDILIBRE itself runs — the live answer shows it in
 * {@code searchQuery}: {@code simple_query_string} on the text (OR by default, AND, or an exact phrase on the
 * {@code .exact} sub-fields), field weights, {@code cc} when no jurisdiction is given, a pourvoi number as a
 * suffix filter on its digits, a {@code theme} appended to the query and searched in the titles, a
 * {@code function_score} favouring published decisions and the Cour de cassation, and the same sorts.
 *
 * <p>Version 2 (2026-12-24, measured against cached live answers on poney's full index): the whole text is
 * scored as one field ({@code combined_fields}, BM25F over the zones, like JUDILIBRE's single {@code text}
 * field — first-page overlap 0.13 → 0.62); no query, no result (JUDILIBRE answers nothing without a text);
 * {@code sort=date} only with {@code order}; {@code exact} is a phrase on the {@code .exact} fields for the
 * text and the zones (no weights), a plain AND on visa, summary and themes.
 *
 * <p>Version 3 (2026-12-25): {@code exact} on the whole text is a phrase on {@code text_exact}, one field holding
 * the whole text (copied from the zones), like JUDILIBRE's {@code text.exact}; the {@code .exact} analysis keeps
 * the accents (JUDILIBRE finds 20 « vice cache » at the cours d'appel, the literal spelling, not the 6 022
 * « vice caché »). Simulated on eight exact queries: first-page overlap 0.49 → 0.95, same first decision in all.
 *
 * <p>Version 4 (2026-12-29): JUDILIBRE's fallback. An {@code operator=and} text query that finds nothing is run
 * again with {@code or}, and the answer says {@code relaxed} ({@link #relaxed}). Measured live on « obligation de
 * conseil information prestataire informatique client profane » (cc, Bulletin): 0 with {@code and}, then 64 530
 * with {@code relaxed} — the local copy with {@code or} finds 64 531, the same first four decisions. The long
 * questions assistants ask were answered by nothing locally (shadow: 7 of the 11 worst misses of v3).
 *
 * <p>{@link #VERSION} is part of every shadow measurement: any change to this translation increments it, and
 * the comparisons start again from zero for the new version (§11).
 */
public final class SearchTranslation {

    /** Version of this translation (shadow measurements are kept per version). */
    public static final int VERSION = 4;

    static final int MAX_PAGE_SIZE = 50;
    static final int MAX_WINDOW = 10_000;
    static final int DEFAULT_PAGE_SIZE = 10;

    /** Zones and other searchable fields: ES field(s), weight in the query (JUDILIBRE's). */
    private static final Map<String, Integer> FIELD_WEIGHTS = new LinkedHashMap<>();
    static {
        FIELD_WEIGHTS.put("summary", 10);
        FIELD_WEIGHTS.put("themes", 10);
        FIELD_WEIGHTS.put("visa", 10);
        FIELD_WEIGHTS.put("introduction", 2);
        FIELD_WEIGHTS.put("expose", 3);
        FIELD_WEIGHTS.put("moyens", 3);
        FIELD_WEIGHTS.put("motivations", 6);
        FIELD_WEIGHTS.put("dispositif", 6);
        FIELD_WEIGHTS.put("annexes", 2);
    }
    /** The zones: a field each, like JUDILIBRE's zone fields. */
    static final List<String> ZONES = List.of("introduction", "expose", "moyens", "motivations", "dispositif", "annexes");
    /** simple_query_string operators in a query: then the whole text keeps simple_query_string. */
    private static final Pattern SYNTAX = Pattern.compile("[\"|*()~]|(^|\\s)[-+]");   // « sous-traitant » is a word
    /** The whole text: every zone plus what lies outside them (indexed once, §6). */
    static final List<String> TEXT_FIELDS = List.of("introduction", "expose", "moyens", "motivations", "dispositif",
            "annexes", "hors_zone");
    /** The whole text in one field, accents kept: the exact phrase on the whole text (JUDILIBRE's text.exact). */
    static final String TEXT_EXACT = "text_exact";
    /** Array filters of the contract and their keyword field. */
    private static final Map<String, String> TERMS = new LinkedHashMap<>();
    static {
        TERMS.put("type", "type");
        TERMS.put("jurisdiction", "jurisdiction");
        TERMS.put("chamber", "chamber");
        TERMS.put("formation", "formation");
        TERMS.put("location", "location");
        TERMS.put("publication", "publication");
        TERMS.put("solution", "solution");
        TERMS.put("withFileOfType", "file_types");
    }
    /** Array parameters echoed in the answer's {@code query} (always present, empty when not given). */
    static final List<String> ECHO_ARRAYS = List.of("field", "type", "theme", "chamber", "formation", "jurisdiction",
            "location", "publication", "solution");
    /** A pourvoi number (« 21-14.567 », « 2114567 ») or a docket number (« 21/01234 »). */
    private static final Pattern NUMBER = Pattern.compile("\\d{2}[-. ]?\\d{2}[-. ]?\\d{3}|\\d{2}/\\d{3,6}");

    private static final ObjectMapper M = JsonMapper.builder().build();

    /**
     * @param body       the ES search body (query, sort, from/size, highlight, track_total_hits)
     * @param highlights ES field → key of the {@code highlights} object in the answer
     * @param category   shadow category: numero, visa, filtres or texte
     */
    public record Translation(ObjectNode body, int page, int pageSize, boolean hasQuery, boolean number,
            Map<String, String> highlights, String category, ObjectNode echo) {

        /** No text and no number: JUDILIBRE answers nothing (total 0), whatever the filters. */
        public boolean empty() {
            return !hasQuery && !number;
        }
    }

    /** A request JUDILIBRE would refuse: status 400 or 416, message. */
    public static final class Rejected extends RuntimeException {

        final int status;

        Rejected(int status, String message) {
            super(message);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    private SearchTranslation() {
    }

    /** @param params the request parameters, each a list of values (empty values already dropped) */
    public static Translation of(Map<String, List<String>> params) {
        int pageSize = intParam(params, "page_size", DEFAULT_PAGE_SIZE);
        int page = intParam(params, "page", 0);
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE || page < 0) {
            throw new Rejected(400, "page_size doit être entre 1 et " + MAX_PAGE_SIZE + ", page positive");
        }
        if ((long) (page + 1) * pageSize > MAX_WINDOW) {
            throw new Rejected(416, "au-delà des " + MAX_WINDOW + " premiers résultats");
        }
        String query = first(params, "query").strip();
        List<String> themes = params.getOrDefault("theme", List.of());
        List<String> fields = params.getOrDefault("field", List.of());
        String operator = first(params, "operator").toLowerCase(Locale.ROOT);
        boolean number = !query.isEmpty() && NUMBER.matcher(query).matches();
        String text = String.join(" ", concat(query.isEmpty() ? List.of() : List.of(query), themes)).strip();
        boolean hasQuery = !text.isEmpty();

        ObjectNode bool = M.createObjectNode();
        ArrayNode filter = bool.putArray("filter");
        Map<String, String> highlights = new LinkedHashMap<>();
        if (number) {
            filter.addObject().putObject("wildcard").putObject("number_digits")
                    .put("value", "*" + query.replaceAll("\\D", ""));
        } else if (hasQuery) {
            bool.set("must", textQuery(text, operator, themes.isEmpty() ? fields : List.of("themes"), highlights));
        }
        for (Map.Entry<String, String> t : TERMS.entrySet()) {
            List<String> values = t.getKey().equals("jurisdiction") && params.getOrDefault("jurisdiction", List.of()).isEmpty()
                    ? List.of("cc")
                    : params.getOrDefault(t.getKey(), List.of());
            if (!values.isEmpty()) {
                ArrayNode arr = filter.addObject().putObject("terms").putArray(t.getValue());
                values.forEach(arr::add);
            }
        }
        String particular = first(params, "particularInterest");
        if (particular.equalsIgnoreCase("true")) {
            filter.addObject().putObject("term").put("particular_interest", true);
        }
        dateRange(params, filter);

        ObjectNode body = M.createObjectNode();
        body.set("query", functionScore(bool, hasQuery || number));
        body.put("from", page * pageSize);
        body.put("size", pageSize);
        body.put("track_total_hits", true);
        body.put("track_scores", true);
        body.set("_source", M.getNodeFactory().booleanNode(false));
        // JUDILIBRE sorts by date only when an order is given; otherwise by score
        body.set("sort", sort(first(params, "order").isEmpty() ? "" : first(params, "sort"), first(params, "order")));
        if (!highlights.isEmpty()) {
            ObjectNode hl = body.putObject("highlight");
            if (operator.equals("exact") && hasQuery && !number
                    && (fields.isEmpty() || fields.contains("text")) && themes.isEmpty()) {
                // the phrase is searched in text_exact (not stored): highlighted as a phrase in the zones
                ObjectNode q = hl.putObject("highlight_query").putObject("simple_query_string");
                q.put("query", "\"" + text.replace("\"", "") + "\"");
                ArrayNode hq = q.putArray("fields");
                TEXT_FIELDS.forEach(f -> hq.add(f + ".exact"));
                q.put("default_operator", "AND");
            }
            ArrayNode hf = hl.putArray("fields");   // the Java client's form: [{field: {}}]
            highlights.keySet().forEach(f -> hf.addObject().putObject(f));
        }
        return new Translation(body, page, pageSize, hasQuery, number, highlights,
                category(query, fields, number), echo(params));
    }

    /** Shadow category of a request (§11). */
    static String category(String query, List<String> fields, boolean number) {
        if (number) {
            return "numero";
        }
        if (fields.contains("visa")) {
            return "visa";
        }
        return query.isBlank() ? "filtres" : "texte";
    }

    private static ObjectNode textQuery(String text, String operator, List<String> fields,
            Map<String, String> highlights) {
        boolean exact = operator.equals("exact");
        boolean and = exact || operator.equals("and");
        List<String> wanted = fields.isEmpty() ? List.of("text") : fields;
        boolean textual = wanted.stream().anyMatch(f -> f.equals("text") || ZONES.contains(f));
        boolean wholeText = wanted.contains("text");
        boolean combined = wholeText && !exact && !SYNTAX.matcher(text).find();
        ArrayNode esFields = M.createArrayNode();
        for (String f : wanted) {
            if (f.equals("text")) {
                if (exact) {
                    esFields.add(TEXT_EXACT);
                }
                for (String t : TEXT_FIELDS) {
                    String es = exact ? t + ".exact" : t;
                    if (!combined && !exact) {
                        esFields.add(es);
                    }
                    highlights.put(es, "text");
                }
            } else if (ZONES.contains(f)) {
                String es = exact ? f + ".exact" : f + "^" + FIELD_WEIGHTS.get(f);
                esFields.add(es);
                highlights.put(exact ? f + ".exact" : f, f);
            } else if (FIELD_WEIGHTS.containsKey(f)) {
                esFields.add(f + "^" + FIELD_WEIGHTS.get(f));   // visa, summary, themes: never .exact
                if (!f.equals("themes")) {
                    highlights.put(f, f);
                }
            }
        }
        List<ObjectNode> clauses = new ArrayList<>();
        if (!esFields.isEmpty()) {
            ObjectNode sqs = M.createObjectNode();
            ObjectNode q = sqs.putObject("simple_query_string");
            q.put("query", exact && textual ? "\"" + text.replace("\"", "") + "\"" : text);
            q.set("fields", esFields);
            q.put("default_operator", and ? "AND" : "OR");
            q.put("auto_generate_synonyms_phrase_query", !exact);
            q.put("fuzzy_max_expansions", exact ? 0 : 50);
            q.put("fuzzy_transpositions", !exact);
            clauses.add(sqs);
        }
        if (combined) {
            ObjectNode cf = M.createObjectNode();
            ObjectNode q = cf.putObject("combined_fields");
            q.put("query", text);
            ArrayNode f = q.putArray("fields");
            TEXT_FIELDS.forEach(f::add);
            q.put("operator", and ? "and" : "or");
            clauses.add(cf);
        }
        if (clauses.size() == 1) {
            return clauses.getFirst();
        }
        ObjectNode dm = M.createObjectNode();
        ArrayNode queries = dm.putObject("dis_max").putArray("queries");   // per document, the best field set
        clauses.forEach(queries::add);
        return dm;
    }

    /** JUDILIBRE's ranking: ×50 Bulletin, ×10 Rapport, ×5 communiqué, ×2 Lettre, ×0.1 others; ×0.1 outside cc. */
    private static ObjectNode functionScore(ObjectNode bool, boolean weighted) {
        ObjectNode fs = M.createObjectNode().putObject("function_score");
        fs.putObject("query").set("bool", bool);
        fs.put("boost", 5);
        if (weighted) {
            ArrayNode functions = fs.putArray("functions");
            weight(functions, "publication", "b", 50);
            weight(functions, "publication", "r", 10);
            weight(functions, "publication", "c", 5);
            weight(functions, "publication", "l", 2);
            weight(functions, "publication", "n", 0.1);
            for (String j : List.of("ca", "tj", "tcom", "cph")) {
                weight(functions, "jurisdiction", j, 0.1);
            }
        }
        fs.put("score_mode", "max");
        fs.put("boost_mode", "multiply");
        return (ObjectNode) M.createObjectNode().set("function_score", fs);
    }

    private static void weight(ArrayNode functions, String field, String value, double weight) {
        ObjectNode f = functions.addObject();
        f.putObject("filter").putObject("term").put(field, value);
        f.put("weight", weight);
    }

    private static ArrayNode sort(String sort, String order) {
        ArrayNode s = M.createArrayNode();
        String dir = order.equalsIgnoreCase("asc") ? "asc" : "desc";
        if (sort.equalsIgnoreCase("date")) {
            s.addObject().putObject("decision_date").put("order", dir);
        } else {
            s.addObject().putObject("_score").put("order", "desc");
            s.addObject().putObject("decision_date").put("order", "desc");
        }
        return s;
    }

    private static void dateRange(Map<String, List<String>> params, ArrayNode filter) {
        String start = first(params, "date_start");
        String end = first(params, "date_end");
        if (start.isEmpty() && end.isEmpty()) {
            return;
        }
        ObjectNode range = filter.addObject().putObject("range").putObject("decision_date");
        if (!start.isEmpty()) {
            range.put("gte", start);
        }
        if (!end.isEmpty()) {
            range.put("lte", end);
        }
    }

    /** The {@code query} object of the answer: the parameters given, every array parameter present. */
    static ObjectNode echo(Map<String, List<String>> params) {
        ObjectNode echo = M.createObjectNode();
        params.forEach((k, v) -> {
            if (ECHO_ARRAYS.contains(k) || v.size() > 1) {
                ArrayNode a = echo.putArray(k);
                v.forEach(a::add);
            } else if (k.equals("page") || k.equals("page_size")) {
                echo.put(k, intParam(params, k, 0));
            } else {
                echo.put(k, v.getFirst());
            }
        });
        for (String a : ECHO_ARRAYS) {
            if (!echo.has(a)) {
                echo.putArray(a);
            }
        }
        return echo;
    }

    /**
     * JUDILIBRE's fallback when a text query finds nothing: the same request with {@code operator=or}, or null when
     * there is nothing to relax (no {@code and}: OR already, or an exact phrase, kept as is).
     */
    public static Map<String, List<String>> relaxed(Map<String, List<String>> params) {
        if (!first(params, "operator").equalsIgnoreCase("and")) {
            return null;
        }
        Map<String, List<String>> or = new LinkedHashMap<>(params);
        or.put("operator", List.of("or"));
        return or;
    }

    static String first(Map<String, List<String>> params, String name) {
        List<String> v = params.get(name);
        return v == null || v.isEmpty() ? "" : v.getFirst();
    }

    private static int intParam(Map<String, List<String>> params, String name, int dflt) {
        String v = first(params, name);
        if (v.isEmpty()) {
            return dflt;
        }
        try {
            return Integer.parseInt(v.strip());
        } catch (NumberFormatException e) {
            throw new Rejected(400, name + " doit être un entier");
        }
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    /** The ES body as JSON (for the client's withJson). */
    public static String json(JsonNode body) {
        return body.toString();
    }
}
