package fr.alex_app.mcp.judilibre.local;

import java.io.IOException;
import java.io.StringReader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;

import fr.alex_app.mcp.judilibre.JudilibreSource;
import fr.alex_app.mcp.judilibre.JudilibreTables;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JUDILIBRE contract served from the local copy (docs/JUDILIBRE-importer.md §6, §11): {@code /search} from
 * Elasticsearch (ids, scores, highlights) and Postgres (the decisions as JUDILIBRE sent them), {@code /decision}
 * and {@code /taxonomy} from Postgres, {@code /stats} from Elasticsearch aggregations, {@code /healthcheck}.
 * Any other path is {@link NotLocal}: the caller asks the live API.
 */
public class LocalJudilibreSource implements JudilibreSource, ShadowComparator.Local {

    /** Paths this source answers. */
    public static final Set<String> PATHS = Set.of("/search", "/decision", "/taxonomy", "/stats", "/healthcheck");
    /** decisionShort: the fields of a search result, in JUDILIBRE's order. */
    static final List<String> SHORT_FIELDS = List.of("id", "jurisdiction", "chamber", "number", "numbers", "ecli",
            "formation", "location", "publication", "decision_date", "solution", "solution_alt", "type", "summary",
            "themes", "files", "titlesAndSummaries", "particularInterest");
    /** Fields JUDILIBRE's /decision does not return (kept from /scan for the copy only). */
    static final List<String> NOT_IN_DECISION = List.of("decision_datetime", "update_datetime");
    private static final Duration TAXONOMY_TTL = Duration.ofHours(1);

    /** The path is not served locally. */
    public static final class NotLocal extends RuntimeException {

        public NotLocal(String path) {
            super(path);
        }
    }

    /** An answer JUDILIBRE would give with this HTTP status (400, 404, 416…). */
    public static final class LocalError extends RuntimeException {

        private final int status;

        public LocalError(int status, String message) {
            super(message);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    private final ElasticsearchClient es;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String alias;
    private final Clock clock;
    private volatile Taxonomy taxonomy;

    public LocalJudilibreSource(ElasticsearchClient es, JdbcTemplate jdbc, ObjectMapper json, String prefix, Clock clock) {
        this.es = es;
        this.jdbc = jdbc;
        this.json = json;
        this.alias = prefix + "_judilibre";
        this.clock = clock;
    }

    @Override
    public JsonNode get(String path, Map<String, ?> query) {
        Map<String, List<String>> params = params(query);
        try {
            return switch (path) {
                case "/search" -> search(params);
                case "/decision" -> decision(params);
                case "/taxonomy" -> taxonomy().answer(params, json);
                case "/stats" -> LocalStats.answer(es, alias, params, json);
                case "/healthcheck" -> healthcheck();
                default -> throw new NotLocal(path);
            };
        } catch (SearchTranslation.Rejected e) {
            throw new LocalError(e.status(), e.getMessage());
        } catch (IOException e) {
            throw new IllegalStateException("copie locale JUDILIBRE : " + e.getMessage(), e);
        }
    }

    /** Parameters as lists of non-empty strings (repeated parameters, comma lists left as given). */
    public static Map<String, List<String>> params(Map<String, ?> query) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        query.forEach((k, v) -> {
            List<String> values = new ArrayList<>();
            for (Object x : v instanceof List<?> l ? l : v instanceof String[] a ? List.of(a) : List.of(v == null ? "" : v)) {
                if (x != null && !String.valueOf(x).isEmpty()) {
                    values.add(String.valueOf(x));
                }
            }
            if (!values.isEmpty()) {
                out.put(k, values);
            }
        });
        return out;
    }

    // ------------------------------------------------------------------ /search

    /** The ids of a /search answer computed locally, without Postgres (shadow comparisons). */
    public record Ids(List<String> ids, long total, String category) {
    }

    /** Only the ids and the total of a /search (shadow mode: no _source, no highlight, no Postgres). */
    @Override
    public Ids searchIds(Map<String, ?> query) throws IOException {
        Searched s = searched(params(query), false);
        return new Ids(s.hits().stream().map(Hit::id).toList(), s.total(), s.translation().category());
    }

    /**
     * A /search run: the translation, then, like JUDILIBRE, the same request with {@code or} when an {@code and}
     * text query finds nothing ({@code relaxed}: the answer then carries the relaxed results, and its highlights).
     * No text: nothing, like JUDILIBRE. {@code highlight}: false for the shadow (ids only).
     */
    private Searched searched(Map<String, List<String>> params, boolean highlight) throws IOException {
        SearchTranslation.Translation t = SearchTranslation.of(params);
        if (t.empty()) {
            return new Searched(t, t, null, false);
        }
        SearchResponse<Void> res = run(body(t, highlight));
        boolean relaxed = total(res) == 0 && t.hasQuery();
        Map<String, List<String>> or = relaxed ? SearchTranslation.relaxed(params) : null;
        if (or == null) {
            return new Searched(t, t, res, relaxed);
        }
        SearchTranslation.Translation r = SearchTranslation.of(or);
        return new Searched(t, r, run(body(r, highlight)), true);
    }

    private static ObjectNode body(SearchTranslation.Translation t, boolean highlight) {
        if (!highlight) {
            t.body().remove("highlight");
        }
        return t.body();
    }

    private static long total(SearchResponse<Void> res) {
        return res == null || res.hits().total() == null ? 0 : res.hits().total().value();
    }

    /** `translation`: the request as asked (echo, page); `ran`: the one whose results are served (highlights). */
    private record Searched(SearchTranslation.Translation translation, SearchTranslation.Translation ran,
            SearchResponse<Void> response, boolean relaxed) {

        long total() {
            return LocalJudilibreSource.total(response);
        }

        List<Hit<Void>> hits() {
            return response == null ? List.of() : response.hits().hits();
        }
    }

    JsonNode search(Map<String, List<String>> params) throws IOException {
        Searched s = searched(params, true);
        SearchTranslation.Translation t = s.translation();
        SearchResponse<Void> res = s.response();
        long total = s.total();
        double max = res == null || res.hits().maxScore() == null ? 0 : res.hits().maxScore();
        List<Hit<Void>> hits = s.hits();
        Map<String, JsonNode> docs = docs(hits.stream().map(Hit::id).toList());
        boolean resolve = "true".equalsIgnoreCase(SearchTranslation.first(params, "resolve_references"));

        ObjectNode page = json.createObjectNode();
        page.put("page", t.page());
        page.put("page_size", t.pageSize());
        page.set("query", t.echo());
        page.put("total", total);
        page.put("previous_page", t.page() > 0 ? pageLink(params, t.page() - 1) : null);
        long next = (long) (t.page() + 1) * t.pageSize();
        page.put("next_page", next < total && next < SearchTranslation.MAX_WINDOW ? pageLink(params, t.page() + 1) : null);
        page.put("took", res == null ? 0 : res.took());
        page.put("max_score", max);
        page.put("relaxed", s.relaxed());
        ArrayNode results = page.putArray("results");
        for (Hit<Void> h : hits) {
            JsonNode doc = docs.get(h.id());
            if (doc == null) {
                continue;   // indexed but deleted since: the outbox removes it at the next sync
            }
            ObjectNode r = results.addObject();
            r.put("score", max > 0 && h.score() != null ? h.score() / max : 0);
            r.set("highlights", highlights(h, s.ran().highlights()));
            for (String f : SHORT_FIELDS) {
                if (doc.has(f)) {
                    r.set(f, doc.get(f));
                }
            }
            if (!r.has("publication")) {
                r.putArray("publication");   // like JUDILIBRE: an empty list, never absent
            }
            if (resolve) {
                taxonomy().resolve(r);
            }
        }
        return page;
    }

    private SearchResponse<Void> run(ObjectNode body) throws IOException {
        return es.search(SearchRequest.of(b -> b.index(alias).withJson(new StringReader(body.toString()))), Void.class);
    }

    private ObjectNode highlights(Hit<Void> hit, Map<String, String> keys) {
        ObjectNode out = json.createObjectNode();
        hit.highlight().forEach((field, fragments) -> {
            String key = keys.getOrDefault(field, field);
            ArrayNode a = out.has(key) ? (ArrayNode) out.get(key) : out.putArray(key);
            fragments.forEach(a::add);
        });
        return out;
    }

    /** The stored API responses of these decisions, by id (primary key reads). */
    private Map<String, JsonNode> docs(List<String> ids) {
        Map<String, JsonNode> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        jdbc.query("SELECT id, doc FROM " + JudilibreTables.DECISION + " WHERE id = ANY (?)",
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("text", ids.toArray())),
                rs -> {
                    out.put(rs.getString(1), json.readTree(rs.getString(2)));
                });
        return out;
    }

    /** next_page / previous_page: the request's query string with another page. */
    static String pageLink(Map<String, List<String>> params, int page) {
        StringBuilder b = new StringBuilder();
        params.forEach((k, values) -> {
            if (!k.equals("page")) {
                values.forEach(v -> b.append(b.isEmpty() ? "" : "&").append(enc(k)).append('=').append(enc(v)));
            }
        });
        return b.append(b.isEmpty() ? "" : "&").append("page=").append(page).toString();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ /decision

    JsonNode decision(Map<String, List<String>> params) {
        String id = SearchTranslation.first(params, "id");
        if (id.isEmpty()) {
            throw new LocalError(400, "id manquant");
        }
        List<ObjectNode> found = jdbc.query("SELECT doc, text FROM " + JudilibreTables.DECISION + " WHERE id = ?",
                (rs, i) -> {
                    ObjectNode d = (ObjectNode) json.readTree(rs.getString(1));
                    String text = rs.getString(2);
                    if (text != null) {
                        d.put("text", text);
                    }
                    return d;
                }, id);
        if (found.isEmpty()) {
            throw new LocalError(404, "décision introuvable : " + id);
        }
        ObjectNode d = found.getFirst();
        NOT_IN_DECISION.forEach(d::remove);
        if ("true".equalsIgnoreCase(SearchTranslation.first(params, "resolve_references"))) {
            taxonomy().resolve(d);
        }
        return d;
    }

    /** The ids, among these, the copy holds (primary key reads). */
    @Override
    public Set<String> present(List<String> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new java.util.HashSet<>(jdbc.query("SELECT id FROM " + JudilibreTables.DECISION + " WHERE id = ANY (?)",
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("text", ids.toArray())),
                (rs, i) -> rs.getString(1)));
    }

    /** Update date of a decision in the copy, or null when absent (shadow: /decision comparisons). */
    @Override
    public String updateDate(String id) {
        List<String> d = jdbc.queryForList("SELECT update_date::text FROM " + JudilibreTables.DECISION + " WHERE id = ?",
                String.class, id);
        return d.isEmpty() ? null : d.getFirst() == null ? "" : d.getFirst();
    }

    // ------------------------------------------------------------------ /taxonomy, /healthcheck

    private Taxonomy taxonomy() {
        Taxonomy t = taxonomy;
        if (t == null || clock.instant().isAfter(t.loaded().plus(TAXONOMY_TTL))) {
            t = Taxonomy.load(jdbc, clock.instant());
            taxonomy = t;
        }
        return t;
    }

    private JsonNode healthcheck() throws IOException {
        boolean ok = es.indices().existsAlias(a -> a.name(alias)).value()
                && jdbc.queryForObject("SELECT 1", Integer.class) == 1;
        ObjectNode h = json.createObjectNode();
        h.put("status", ok ? "disponible" : "indisponible");
        return h;
    }

}
