package fr.alex_app.mcp.judilibre;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Une décision JUDILIBRE ({@code decisionFull}, réponse brute de /scan ou /decision avec
 * {@code resolve_references=false}) mise en colonnes pour alex_mcp_judilibre.decision (docs/JUDILIBRE-importer.md §5) :
 * les colonnes servent à filtrer, trier, compter ; {@code doc} garde toute la réponse sauf le texte.
 *
 * @param version la version de la décision, pour la règle « jamais de régression » : {@code update_datetime},
 *                sinon {@code update_date} à 00:00 UTC
 */
public record DecisionRow(String id, String jurisdiction, String location, String chamber, String formation,
        String type, String solution, String solutionAlt, List<String> publication, List<String> themes,
        String number, List<String> numbers, String ecli, String portalis, String nac, String source,
        LocalDate decisionDate, LocalDate updateDate, Instant version, boolean particularInterest,
        boolean partial, boolean toBeDeleted, List<String> fileTypes, String summary, String text, String doc) {

    public static DecisionRow of(JsonNode raw) {
        // Postgres refuse le caractère NUL dans text comme dans jsonb : on le retire partout (observé en
        // production dans des textes de la Cour de cassation)
        JsonNode d = withoutNul(raw);
        String id = str(d, "id");
        if (id == null) {
            throw new IllegalArgumentException("décision sans id");
        }
        ObjectNode doc = ((ObjectNode) d).deepCopy();
        doc.remove("text");
        LocalDate updateDate = date(str(d, "update_date"));
        Instant version = instant(str(d, "update_datetime"));
        if (version == null && updateDate != null) {
            version = updateDate.atStartOfDay(ZoneOffset.UTC).toInstant();
        }
        List<String> fileTypes = new ArrayList<>();
        for (JsonNode f : d.path("files")) {
            String t = str(f, "type");
            if (t != null && !fileTypes.contains(t)) {
                fileTypes.add(t);
            }
        }
        return new DecisionRow(id, orElse(str(d, "jurisdiction"), "?"), str(d, "location"), str(d, "chamber"),
                str(d, "formation"), str(d, "type"), str(d, "solution"), str(d, "solution_alt"),
                strings(d.path("publication")), strings(d.path("themes")), str(d, "number"),
                strings(d.path("numbers")), str(d, "ecli"), str(d, "portalis"), str(d, "nac"), str(d, "source"),
                date(str(d, "decision_date")), updateDate, version, d.path("particularInterest").asBoolean(false),
                d.path("partial").asBoolean(false), d.path("to_be_deleted").asBoolean(false), fileTypes,
                str(d, "summary"), str(d, "text"), doc.toString());
    }

    static final String NUL = "\u0000";

    /** Une copie sans caractère NUL, ni dans les valeurs ni dans les noms de champs ; l'original s'il n'en a pas. */
    static JsonNode withoutNul(JsonNode n) {
        if (!n.toString().contains("\\u0000")) {
            return n;
        }
        return clean(n);
    }

    private static JsonNode clean(JsonNode n) {
        if (n.isString()) {
            return tools.jackson.databind.node.StringNode.valueOf(n.asString("").replace(NUL, ""));
        }
        if (n.isObject()) {
            ObjectNode out = tools.jackson.databind.node.JsonNodeFactory.instance.objectNode();
            for (var e : n.properties()) {
                out.set(e.getKey().replace(NUL, ""), clean(e.getValue()));
            }
            return out;
        }
        if (n.isArray()) {
            var out = tools.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
            for (JsonNode v : n) {
                out.add(clean(v));
            }
            return out;
        }
        return n;
    }

    private static String str(JsonNode n, String field) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull() || v.isContainer()) {
            return null;
        }
        String s = v.asString("");
        return s.isEmpty() ? null : s;
    }

    private static String orElse(String v, String other) {
        return v == null ? other : v;
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        if (array.isArray()) {
            for (JsonNode v : array) {
                if (v.isValueNode() && !v.isNull()) {
                    out.add(v.asString(""));
                }
            }
        } else if (array.isValueNode() && !array.isNull() && !array.asString("").isEmpty()) {
            out.add(array.asString(""));
        }
        return out;
    }

    /** {@code yyyy-MM-dd} (ou le début d'un horodatage) ; illisible ou année hors de Postgres : null. */
    static LocalDate date(String s) {
        if (s == null || s.length() < 10) {
            return null;
        }
        try {
            LocalDate d = LocalDate.parse(s.substring(0, 10));
            return d.getYear() < 1 || d.getYear() > 9999 ? null : d;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static Instant instant(String s) {
        if (s == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(s).toInstant();
        } catch (DateTimeParseException e) {
            try {
                return Instant.parse(s);
            } catch (DateTimeParseException e2) {
                return null;
            }
        }
    }
}
