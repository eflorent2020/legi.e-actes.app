package fr.alex_app.mcp.judilibre;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import fr.alex_app.mcp.FakePiste;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Un faux JUDILIBRE sur le faux PISTE : un jeu de décisions en mémoire servi par /stats, /scan (pages de
 * {@link #pageSize}, curseur {@code searchAfter} dans {@code next_batch}), /transactionalhistory, /decision et
 * /taxonomy, avec l'en-tête x-rate-limit. Le test fait évoluer le jeu (publication, mise à jour, suppression)
 * et peut faire échouer /scan après N appels.
 */
final class FakeJudilibre {

    static final ObjectMapper M = new ObjectMapper();
    static final String RATE = "[{\"window\":50000,\"type\":\"throttle\",\"remaining\":999000},"
            + "{\"window\":0,\"type\":\"throttle\",\"remaining\":19}]";

    record Op(String id, String action, Instant at) {
    }

    final FakePiste piste = new FakePiste();
    final Map<String, ObjectNode> decisions = new ConcurrentHashMap<>();
    final List<Op> history = new CopyOnWriteArrayList<>();
    /** Décisions présentes dans l'historique mais introuvables par /decision (404). */
    final java.util.Set<String> gone = ConcurrentHashMap.newKeySet();
    volatile int pageSize = 2;
    /** Après ce nombre d'appels /scan, /scan répond 502 (−1 : jamais). */
    volatile int failScanAfter = -1;
    final AtomicInteger scanCalls = new AtomicInteger();

    FakeJudilibre() {
        piste.route("/judilibre/stats", r -> ok(stats(params(r.query()))));
        piste.route("/judilibre/scan", r -> {
            if (failScanAfter >= 0 && scanCalls.get() >= failScanAfter) {
                return FakePiste.Response.json(502, "bad gateway");
            }
            scanCalls.incrementAndGet();
            return ok(scan(params(r.query())));
        });
        piste.route("/judilibre/transactionalhistory", r -> ok(history(params(r.query()))));
        piste.route("/judilibre/decision", r -> {
            String id = params(r.query()).getOrDefault("id", "");
            ObjectNode d = decisions.get(id);
            return d == null || gone.contains(id) ? FakePiste.Response.json(404, "{}") : ok(d.toString());
        });
        piste.route("/judilibre/taxonomy", r -> {
            String id = params(r.query()).get("id");
            if (id == null) {
                return ok("{\"result\":[\"cc\",\"type\",\"chamber\"]}");
            }
            return ok("{\"id\":\"" + id + "\",\"result\":{\"k1\":\"Valeur 1\",\"k2\":\"Valeur 2\"}}");
        });
    }

    String url() {
        return piste.url() + "/judilibre";
    }

    String oauthUrl() {
        return piste.oauthUrl();
    }

    int requests(String suffix) {
        return (int) piste.requests().stream().filter(q -> q.path().endsWith(suffix)).count();
    }

    int requests() {
        return (int) piste.requests().stream().filter(q -> q.path().startsWith("/judilibre")).count();
    }

    // ------------------------------------------------------------------ jeu de décisions

    ObjectNode put(String id, String juri, String decisionDate, String updatedAt) {
        ObjectNode d = M.createObjectNode();
        d.put("id", id);
        d.put("jurisdiction", juri);
        d.put("decision_date", decisionDate);
        d.put("update_date", updatedAt.substring(0, 10));
        d.put("update_datetime", updatedAt);
        d.put("number", "N-" + id);
        d.putArray("numbers").add("N-" + id);
        d.put("text", "Texte de la décision " + id + " version " + updatedAt);
        d.putObject("zones").putArray("motivations").addObject().put("start", 0).put("end", 10);
        decisions.put(id, d);
        return d;
    }

    void publish(String id, String juri, String decisionDate, Instant at) {
        put(id, juri, decisionDate, at.toString());
        history.add(new Op(id, "created", at));
    }

    void update(String id, Instant at) {
        ObjectNode d = decisions.get(id);
        put(id, d.path("jurisdiction").asString(""), d.path("decision_date").asString(""), at.toString());
        history.add(new Op(id, "updated", at));
    }

    void remove(String id, Instant at) {
        decisions.remove(id);
        history.add(new Op(id, "deleted", at));
    }

    // ------------------------------------------------------------------ réponses

    private static FakePiste.Response ok(String body) {
        return FakePiste.Response.json(200, body).withHeader("x-rate-limit", RATE);
    }

    private String stats(Map<String, String> q) {
        String juri = q.getOrDefault("jurisdiction", "cc");
        Map<String, Integer> years = new TreeMap<>();
        int total = 0;
        for (ObjectNode d : decisions.values()) {
            if (!juri.equals(d.path("jurisdiction").asString(""))) {
                continue;
            }
            total++;
            String date = d.path("decision_date").asString("");
            if (!date.isEmpty()) {
                years.merge(date.substring(0, 4), 1, Integer::sum);
            }
        }
        ObjectNode doc = M.createObjectNode();
        ObjectNode results = doc.putObject("results");
        results.put("total_decisions", total);
        ArrayNode agg = results.putArray("aggregated_data");
        years.forEach((y, n) -> {
            ObjectNode b = agg.addObject();
            b.putObject("key").put("year", y);
            b.put("decisions_count", n);
        });
        return doc.toString();
    }

    private String scan(Map<String, String> q) {
        String juri = q.get("jurisdiction");
        String type = q.getOrDefault("date_type", "creation");
        String field = "update".equals(type) ? "update_date" : "decision_date";
        LocalDate from = q.containsKey("date_start") ? LocalDate.parse(q.get("date_start")) : null;
        LocalDate to = q.containsKey("date_end") ? LocalDate.parse(q.get("date_end")) : null;
        List<ObjectNode> matching = new ArrayList<>();
        for (ObjectNode d : decisions.values()) {
            if (!juri.equals(d.path("jurisdiction").asString("")) || gone.contains(d.path("id").asString(""))) {
                continue;
            }
            String date = d.path(field).asString("");
            if (from != null) {
                if (date.isEmpty()) {
                    continue;
                }
                LocalDate dd = LocalDate.parse(date);
                if (dd.isBefore(from) || dd.isAfter(to)) {
                    continue;
                }
            }
            matching.add(d);
        }
        matching.sort(Comparator.comparing((ObjectNode d) -> d.path(field).asString(""))
                .thenComparing(d -> d.path("id").asString("")));
        int offset = q.containsKey("searchAfter") ? Integer.parseInt(q.get("searchAfter")) : 0;
        int end = Math.min(matching.size(), offset + pageSize);
        ObjectNode doc = M.createObjectNode();
        doc.put("total", matching.size());
        ArrayNode results = doc.putArray("results");
        matching.subList(Math.min(offset, end), end).forEach(results::add);
        if (end < matching.size()) {
            Map<String, String> next = new LinkedHashMap<>(q);
            next.put("searchAfter", Integer.toString(end));
            doc.put("next_batch", query(next));
        } else {
            doc.putNull("next_batch");
        }
        return doc.toString();
    }

    private String history(Map<String, String> q) {
        Instant since = Instant.parse(q.get("date"));
        int size = Integer.parseInt(q.getOrDefault("page_size", "500"));
        int from = q.containsKey("from_id") ? Integer.parseInt(q.get("from_id")) : 0;
        List<Op> after = history.stream().filter(o -> o.at().isAfter(since))
                .sorted(Comparator.comparing(Op::at)).toList();
        int end = Math.min(after.size(), from + size);
        ObjectNode doc = M.createObjectNode();
        doc.put("total", after.size());
        ArrayNode t = doc.putArray("transactions");
        for (Op o : after.subList(Math.min(from, end), end)) {
            t.addObject().put("id", o.id()).put("action", o.action()).put("date", o.at().toString());
        }
        if (end < after.size()) {
            Map<String, String> next = new LinkedHashMap<>(q);
            next.put("from_id", Integer.toString(end));
            doc.put("next_page", query(next));
        }
        return doc.toString();
    }

    static Map<String, String> params(String query) {
        Map<String, String> out = new LinkedHashMap<>();
        if (query == null) {
            return out;
        }
        for (String kv : query.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) {
                out.put(kv.substring(0, i), URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    private static String query(Map<String, String> q) {
        StringBuilder b = new StringBuilder();
        q.forEach((k, v) -> b.append(b.isEmpty() ? "" : "&").append(k).append('=')
                .append(java.net.URLEncoder.encode(v, StandardCharsets.UTF_8)));
        return b.toString();
    }
}
