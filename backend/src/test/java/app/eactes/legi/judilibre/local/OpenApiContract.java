package app.eactes.legi.judilibre.local;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks a JSON answer against a schema of the vendored contract openapi/judilibre.json — the subset the
 * contract uses: $ref, allOf, type, required, properties, items, nullable. Lists every violation.
 */
final class OpenApiContract {

    private static final JsonNode SPEC = load();
    private final Set<String> tolerated;

    /**
     * @param tolerated properties where JUDILIBRE itself departs from its schema (absent though required, or
     *                  null though not nullable, or of another type — e.g. solution for cph, nac, titlesAndSummaries):
     *                  not reported
     */
    OpenApiContract(Set<String> tolerated) {
        this.tolerated = tolerated;
    }

    private static JsonNode load() {
        try {
            return JsonMapper.builder().build()
                    .readTree(Files.readString(Path.of("src/main/resources/openapi/judilibre.json")));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String last(String at) {
        return at.substring(at.lastIndexOf('.') + 1);
    }

    List<String> check(JsonNode value, String schema) {
        List<String> errors = new ArrayList<>();
        check(value, SPEC.path("components").path("schemas").path(schema), "$", errors);
        return errors;
    }

    private void check(JsonNode v, JsonNode s, String at, List<String> errors) {
        if (s.has("$ref")) {
            String name = s.get("$ref").asString().replace("#/components/schemas/", "");
            check(v, SPEC.path("components").path("schemas").path(name), at, errors);
            return;
        }
        for (JsonNode part : s.path("allOf")) {
            check(v, part, at, errors);
        }
        if (v == null || v.isNull()) {
            if (!s.path("nullable").asBoolean(false) && s.has("type") && !tolerated.contains(last(at))) {
                errors.add(at + ": null");
            }
            return;
        }
        String type = s.path("type").asString("");
        boolean ok = switch (type) {
            case "object" -> v.isObject();
            case "array" -> v.isArray();
            case "string" -> v.isString();
            case "integer" -> v.isIntegralNumber();
            case "number" -> v.isNumber();
            case "boolean" -> v.isBoolean();
            default -> true;
        };
        if (!ok) {
            if (!tolerated.contains(last(at))) {   // a type the live API also departs from
                errors.add(at + ": " + type + " attendu, " + v.getNodeType() + " reçu");
            }
            return;
        }
        for (JsonNode r : s.path("required")) {
            if (!v.has(r.asString()) && !tolerated.contains(r.asString())) {
                errors.add(at + "." + r.asString() + ": absent");
            }
        }
        s.path("properties").properties().forEach(p -> {
            if (v.has(p.getKey())) {
                check(v.get(p.getKey()), p.getValue(), at + "." + p.getKey(), errors);
            }
        });
        if (v.isArray() && s.has("items")) {
            for (int i = 0; i < v.size(); i++) {
                check(v.get(i), s.get("items"), at + "[" + i + "]", errors);
            }
        }
    }
}
