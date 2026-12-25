package fr.alex_app.mcp.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Paramètres des outils MCP : déclaration unique (schéma JSON montré à l'assistant + conversion des
 * arguments reçus) et contrôles communs (types, dates, valeurs permises, bornes). Erreurs en français,
 * lisibles par l'assistant. Port de src/mcp/args.ts (plugin Obsidian e-actes) : mêmes sémantiques
 * (vide = absent, arguments non déclarés ignorés, casse des valeurs énumérées ignorée).
 */
public final class Params {

    public enum Type {
        STRING, INTEGER, BOOLEAN, ARRAY;

        String json() {
            return switch (this) {
                case STRING -> "string";
                case INTEGER -> "integer";
                case BOOLEAN -> "boolean";
                case ARRAY -> "array";
            };
        }
    }

    /** Un paramètre déclaré : type, description, valeurs permises, bornes, obligatoire, format date. */
    public static final class Param {

        private final Type type;
        private String description;
        private List<String> enumValues;
        private Integer minimum;
        private Integer maximum;
        private boolean required;
        private boolean date;

        private Param(Type type, String description) {
            this.type = type;
            this.description = description;
        }

        public static Param string(String description) {
            return new Param(Type.STRING, description);
        }

        public static Param integer(String description) {
            return new Param(Type.INTEGER, description);
        }

        public static Param bool(String description) {
            return new Param(Type.BOOLEAN, description);
        }

        /** Tableau de chaînes (valeurs éventuellement énumérées par {@link #oneOf}). */
        public static Param strings(String description) {
            return new Param(Type.ARRAY, description);
        }

        public Param required() {
            required = true;
            return this;
        }

        public Param date(boolean on) {
            date = on;
            return this;
        }

        public Param oneOf(List<String> values) {
            enumValues = List.copyOf(values);
            return this;
        }

        public Param between(int min, int max) {
            minimum = min;
            maximum = max;
            return this;
        }
    }

    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private final ObjectMapper mapper;
    private final Map<String, Param> declared = new LinkedHashMap<>();

    public Params(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public Params add(String name, Param p) {
        declared.put(name, p);
        return this;
    }

    /** Schéma JSON (inputSchema MCP) : types, descriptions, énumérations, bornes, obligatoires. */
    public ObjectNode inputSchema() {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        List<String> required = new ArrayList<>();
        for (Map.Entry<String, Param> e : declared.entrySet()) {
            Param p = e.getValue();
            ObjectNode prop = properties.putObject(e.getKey());
            prop.put("type", p.type.json());
            String description = p.description == null || p.description.isBlank() ? null
                    : p.description + (p.date ? " (AAAA-MM-JJ)" : "");
            if (p.date && description == null) {
                description = "(AAAA-MM-JJ)";
            }
            if (description != null) {
                prop.put("description", description);
            }
            if (p.date) {
                prop.put("pattern", "^\\d{4}-\\d{2}-\\d{2}$");
            }
            if (p.minimum != null) {
                prop.put("minimum", p.minimum);
            }
            if (p.maximum != null) {
                prop.put("maximum", p.maximum);
            }
            if (p.enumValues != null) {
                if (p.type == Type.ARRAY) {
                    ObjectNode items = prop.putObject("items");
                    items.put("type", "string");
                    addStrings(items.putArray("enum"), p.enumValues);
                } else {
                    addStrings(prop.putArray("enum"), p.enumValues);
                }
            }
            if (p.required) {
                required.add(e.getKey());
            }
        }
        if (!required.isEmpty()) {
            addStrings(schema.putArray("required"), required);
        }
        return schema;
    }

    private static void addStrings(tools.jackson.databind.node.ArrayNode array, List<String> values) {
        values.forEach(array::add);
    }

    /**
     * Arguments reçus de l'assistant, convertis et contrôlés : types, obligatoires, dates, valeurs
     * permises (casse ignorée, valeur de la liste renvoyée). Les arguments non déclarés sont ignorés ;
     * vide (chaîne blanche, null, absent) = absent. Erreurs : IllegalArgumentException, lisible.
     */
    public Map<String, Object> parse(JsonNode args) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Param> e : declared.entrySet()) {
            String name = e.getKey();
            Param p = e.getValue();
            Object v = convert(name, p, args == null ? null : args.get(name));
            if (v == null) {
                if (p.required) {
                    throw new IllegalArgumentException("Paramètre « " + name + " » obligatoire.");
                }
                continue;
            }
            if (p.date && !(v instanceof String s && ISO_DATE.matcher(s).matches())) {
                throw new IllegalArgumentException(name + " invalide : « " + show(v) + " » (format AAAA-MM-JJ attendu).");
            }
            if (p.enumValues != null) {
                v = v instanceof List<?> list
                        ? list.stream().map(x -> oneOf(name, String.valueOf(x), p.enumValues)).toList()
                        : oneOf(name, String.valueOf(v), p.enumValues);
            }
            out.put(name, v);
        }
        return out;
    }

    /** Un argument converti selon son type déclaré ; null si absent ou vide (chaîne vide = absent). */
    private static Object convert(String name, Param p, JsonNode v) {
        if (v == null || v.isNull() || v.isMissingNode()) {
            return null;
        }
        if (v.isString() && v.asString("").isEmpty()) {
            return null;
        }
        switch (p.type) {
            case STRING: {
                String s = text(v).trim();
                return s.isEmpty() ? null : s;
            }
            case INTEGER: {
                double d;
                if (v.isNumber()) {
                    d = v.asDouble();
                } else {
                    try {
                        d = Double.parseDouble(text(v).trim());
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException(name + " invalide : « " + text(v) + " » (nombre attendu).");
                    }
                }
                if (!Double.isFinite(d)) {
                    throw new IllegalArgumentException(name + " invalide : « " + text(v) + " » (nombre attendu).");
                }
                return (int) Math.floor(d);
            }
            case BOOLEAN: {
                if (v.isBoolean()) {
                    return v.asBoolean();
                }
                String s = text(v).trim();
                if (s.isEmpty()) {
                    return null;
                }
                return !s.equalsIgnoreCase("false");
            }
            case ARRAY: {
                List<String> list = new ArrayList<>();
                if (v.isArray()) {
                    for (JsonNode x : v) {
                        String s = text(x).trim();
                        if (!s.isEmpty()) {
                            list.add(s);
                        }
                    }
                } else {
                    for (String x : text(v).split(",")) {
                        if (!x.trim().isEmpty()) {
                            list.add(x.trim());
                        }
                    }
                }
                return list.isEmpty() ? null : List.copyOf(list);
            }
            default:
                return null;
        }
    }

    /** Valeur de la liste égale à {@code v} (casse ignorée), sinon erreur listant les valeurs possibles. */
    static String oneOf(String name, String v, List<String> list) {
        for (String x : list) {
            if (x.equalsIgnoreCase(v)) {
                return x;
            }
        }
        throw new IllegalArgumentException(name + " invalide : « " + v + " ». Valeurs possibles : "
                + String.join(", ", list) + ".");
    }

    /** Entier borné, {@code def} si absent. */
    public static int clampInt(Object v, int min, int max, int def) {
        if (!(v instanceof Integer n)) {
            return def;
        }
        return Math.min(max, Math.max(min, n));
    }

    public static String str(Map<String, Object> args, String name) {
        Object v = args.get(name);
        return v == null ? null : String.valueOf(v);
    }

    public static Integer intOrNull(Map<String, Object> args, String name) {
        return args.get(name) instanceof Integer n ? n : null;
    }

    public static boolean bool(Map<String, Object> args, String name, boolean def) {
        return args.get(name) instanceof Boolean b ? b : def;
    }

    @SuppressWarnings("unchecked")
    public static List<String> list(Map<String, Object> args, String name) {
        return (List<String>) args.get(name);
    }

    /** Représentation courte d'une valeur dans un message d'erreur. */
    private static String show(Object v) {
        return v instanceof List<?> list ? String.join(", ", list.stream().map(String::valueOf).toList())
                : String.valueOf(v);
    }

    private static String text(JsonNode v) {
        return v.isNumber() || v.isBoolean() ? v.asString() : v.asString("");
    }
}
