package fr.alex_app.mcp.judilibre.local;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.aggregations.CompositeBucket;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code /stats} from the index: total, first and last decision date, and counts per key (year, month, or a
 * keyword field), like JUDILIBRE. {@code jurisdiction} defaults to cc. The query statistics of the API
 * (requests per day…) are not reproducible and never returned.
 */
final class LocalStats {

    /** Keys answered with a keyword field of the index. */
    static final Set<String> TERM_KEYS = Set.of("jurisdiction", "location", "source", "chamber", "type", "solution",
            "formation", "nac", "publication");

    private LocalStats() {
    }

    static JsonNode answer(ElasticsearchClient es, String alias, Map<String, List<String>> params, ObjectMapper json)
            throws IOException {
        List<String> juris = list(params, "jurisdiction");
        List<String> locations = list(params, "location");
        List<String> keys = list(params, "keys");
        ObjectNode body = json.createObjectNode();
        body.put("size", 0);
        body.put("track_total_hits", true);
        ArrayNode filter = body.putObject("query").putObject("bool").putArray("filter");
        ArrayNode j = filter.addObject().putObject("terms").putArray("jurisdiction");
        (juris.isEmpty() ? List.of("cc") : juris).forEach(j::add);
        if (!locations.isEmpty()) {
            ArrayNode l = filter.addObject().putObject("terms").putArray("location");
            locations.forEach(l::add);
        }
        String start = SearchTranslation.first(params, "date_start");
        String end = SearchTranslation.first(params, "date_end");
        if (!start.isEmpty() || !end.isEmpty()) {
            ObjectNode r = filter.addObject().putObject("range").putObject("decision_date");
            if (!start.isEmpty()) {
                r.put("gte", start);
            }
            if (!end.isEmpty()) {
                r.put("lte", end);
            }
        }
        if ("true".equalsIgnoreCase(SearchTranslation.first(params, "particularInterest"))) {
            filter.addObject().putObject("term").put("particular_interest", true);
        }
        ObjectNode aggs = body.putObject("aggs");
        aggs.putObject("min").putObject("min").put("field", "decision_date").put("format", "yyyy-MM-dd");
        aggs.putObject("max").putObject("max").put("field", "decision_date").put("format", "yyyy-MM-dd");
        if (!keys.isEmpty()) {
            ObjectNode comp = aggs.putObject("by").putObject("composite");
            comp.put("size", 10_000);
            ArrayNode sources = comp.putArray("sources");
            for (String k : keys) {
                ObjectNode s = sources.addObject().putObject(k);
                switch (k) {
                    case "year" -> s.putObject("date_histogram").put("field", "decision_date")
                            .put("calendar_interval", "year").put("format", "yyyy");
                    case "month" -> s.putObject("date_histogram").put("field", "decision_date")
                            .put("calendar_interval", "month").put("format", "yyyy-MM");
                    default -> {
                        if (!TERM_KEYS.contains(k)) {
                            throw new LocalJudilibreSource.LocalError(400, "clé de statistique inconnue : " + k);
                        }
                        s.putObject("terms").put("field", k);
                    }
                }
            }
        }
        ObjectNode out = json.createObjectNode();
        ObjectNode q = out.putObject("query");
        putList(q, "jurisdiction", juris);
        putList(q, "keys", keys);
        putList(q, "location", locations);
        if (!start.isEmpty()) {
            q.put("date_start", start);
        }
        if (!end.isEmpty()) {
            q.put("date_end", end);
        }
        ObjectNode results = out.putObject("results");
        ArrayNode data = null;
        Map<String, FieldValue> after = null;
        do {
            if (after != null) {
                ObjectNode ak = ((ObjectNode) body.path("aggs").path("by").path("composite")).putObject("after");
                after.forEach((k, v) -> ak.put(k, v._toJsonString()));
            }
            SearchResponse<Void> res = es.search(
                    SearchRequest.of(b -> b.index(alias).withJson(new StringReader(body.toString()))), Void.class);
            if (data == null) {
                results.put("min_decision_date", res.aggregations().get("min").min().valueAsString());
                results.put("max_decision_date", res.aggregations().get("max").max().valueAsString());
                results.put("total_decisions", res.hits().total() == null ? 0 : res.hits().total().value());
                if (keys.isEmpty()) {
                    return out;
                }
                data = results.putArray("aggregated_data");
            }
            var by = res.aggregations().get("by").composite();
            for (CompositeBucket bucket : by.buckets().array()) {
                ObjectNode item = data.addObject();
                ObjectNode key = item.putObject("key");
                bucket.key().forEach((k, v) -> key.put(k, v.isString() ? v.stringValue() : v._toJsonString()));
                item.put("decisions_count", bucket.docCount());
            }
            after = by.buckets().array().size() < 10_000 ? null : by.afterKey();
        } while (after != null);
        return out;
    }

    /** A parameter as a list: repeated, or comma separated (keys=year,month). */
    private static List<String> list(Map<String, List<String>> params, String name) {
        List<String> out = new ArrayList<>();
        for (String v : params.getOrDefault(name, List.of())) {
            for (String p : v.split(",")) {
                if (!p.isBlank()) {
                    out.add(p.strip());
                }
            }
        }
        return out;
    }

    private static void putList(ObjectNode q, String name, List<String> values) {
        ArrayNode a = q.putArray(name);
        values.forEach(a::add);
    }
}
