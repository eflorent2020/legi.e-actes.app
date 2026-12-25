package fr.alex_app.mcp.judilibre.local;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import org.springframework.jdbc.core.JdbcTemplate;

import fr.alex_app.mcp.judilibre.JudilibreTables;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * alex_mcp_judilibre.taxonomy in memory (a few thousand labels, reloaded hourly): the {@code /taxonomy} answers and the
 * key → label resolution of {@code resolve_references=true}. Labels are per taxonomy id and context
 * (the jurisdiction); the empty context is JUDILIBRE's answer without context_value.
 */
record Taxonomy(Map<String, Map<String, Map<String, String>>> labels, Instant loaded) {

    /** Jurisdictions first, as JUDILIBRE lists them. */
    static final List<String> JURISDICTIONS = List.of("cc", "ca", "tj", "tcom", "cph");
    /** Fields of a decision holding taxonomy keys; chamber and location depend on the jurisdiction. */
    static final List<String> RESOLVED = List.of("chamber", "type", "solution", "formation", "location", "publication",
            "source");

    static Taxonomy load(JdbcTemplate jdbc, Instant now) {
        Map<String, Map<String, Map<String, String>>> labels = new TreeMap<>();
        jdbc.query("SELECT id, context_value, key, value FROM " + JudilibreTables.TAXONOMY, rs -> {
            labels.computeIfAbsent(rs.getString(1), x -> new TreeMap<>())
                    .computeIfAbsent(rs.getString(2), x -> new java.util.LinkedHashMap<>())
                    .put(rs.getString(3), rs.getString(4));
        });
        return new Taxonomy(labels, now);
    }

    /** The labels of a taxonomy in a context (falls back to the context-free list). */
    Map<String, String> of(String id, String context) {
        Map<String, Map<String, String>> byContext = labels.getOrDefault(id, Map.of());
        Map<String, String> m = byContext.get(context == null ? "" : context);
        return m != null && !m.isEmpty() ? m : byContext.getOrDefault("", Map.of());
    }

    /** The /taxonomy answer. */
    JsonNode answer(Map<String, List<String>> params, ObjectMapper json) {
        String id = SearchTranslation.first(params, "id");
        String context = SearchTranslation.first(params, "context_value");
        String key = SearchTranslation.first(params, "key");
        String value = SearchTranslation.first(params, "value");
        ObjectNode out = json.createObjectNode();
        if (id.isEmpty()) {
            ArrayNode result = out.putArray("result");
            JURISDICTIONS.stream().filter(j -> of("jurisdiction", "").containsKey(j)).forEach(result::add);
            result.add("all");
            new TreeSet<>(labels.keySet()).forEach(result::add);
            return out;
        }
        if (!labels.containsKey(id)) {
            throw new LocalJudilibreSource.LocalError(400, "taxonomie inconnue : " + id);
        }
        String ctx = context.isEmpty() ? "cc" : context;
        Map<String, String> m = of(id, ctx);
        out.put("id", id);
        if (!key.isEmpty()) {
            String label = m.get(key);
            if (label == null) {
                throw new LocalJudilibreSource.LocalError(404, id + " : clé inconnue " + key);
            }
            out.put("key", key);
            out.put("context_value", ctx);
            out.putObject("result").put("value", label);
            return out;
        }
        if (!value.isEmpty()) {
            String found = m.entrySet().stream().filter(e -> e.getValue().equalsIgnoreCase(value)).map(Map.Entry::getKey)
                    .findFirst().orElseThrow(() -> new LocalJudilibreSource.LocalError(404, id + " : intitulé inconnu " + value));
            out.put("value", value);
            out.put("context_value", ctx);
            out.putObject("result").put("key", found);
            return out;
        }
        if (!context.isEmpty()) {
            out.put("context_value", context);
        }
        ObjectNode result = out.putObject("result");
        m.forEach(result::put);
        return out;
    }

    /** resolve_references=true: keys replaced by labels (jurisdiction last: it is the context of the others). */
    void resolve(ObjectNode d) {
        String juri = d.path("jurisdiction").asString("");
        for (String field : RESOLVED) {
            JsonNode v = d.get(field);
            if (v == null || v.isNull()) {
                continue;
            }
            Map<String, String> m = of(field, juri);
            if (v.isArray()) {
                ArrayNode a = d.putArray(field);
                v.forEach(x -> a.add(m.getOrDefault(x.asString(""), x.asString(""))));
            } else if (v.isString()) {
                d.put(field, m.getOrDefault(v.asString(), v.asString()));
            }
        }
        if (!juri.isEmpty()) {
            d.put("jurisdiction", of("jurisdiction", "").getOrDefault(juri, juri));
        }
    }
}
