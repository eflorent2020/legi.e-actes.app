package fr.alex_app.mcp.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.jsoup.Jsoup;

import tools.jackson.databind.JsonNode;

/**
 * The Elasticsearch document of a JUDILIBRE decision (index {@code <prefix>_judilibre},
 * docs/JUDILIBRE-importer.md §6), built from its row in alex_mcp_judilibre.decision: short metadata from the columns,
 * the full text indexed once, cut into its zones ({@code doc.zones}: start/end offsets in the text), the text
 * outside every zone in {@code hors_zone}.
 */
final class JudilibreDocument {

    /** The zones JUDILIBRE marks in a text, and the ES fields that hold them. */
    static final List<String> ZONES = List.of("introduction", "expose", "moyens", "motivations", "dispositif",
            "annexes");
    static final String OUTSIDE = "hors_zone";

    private JudilibreDocument() {
    }

    /**
     * @param columns the keyword, date and boolean columns already converted (strings, booleans, string
     *                lists); null values are left out
     * @param text    the full text, or null
     * @param doc     the stored API response (without its text)
     */
    static Map<String, Object> of(Map<String, Object> columns, String text, JsonNode doc) {
        Map<String, Object> out = new HashMap<>();
        columns.forEach((k, v) -> {
            if (v != null) {
                out.put(k, v);
            }
        });
        out.put("pub_rank", columns.get("publication") instanceof List<?> l ? pubRank(l) : 0);
        List<String> digits = numberDigits(columns.get("number"), columns.get("numbers"));
        if (!digits.isEmpty()) {
            out.put("number_digits", digits);   // a pourvoi number searched by its digits (« *2114567 »)
        }
        putTexts(out, "visa", doc.path("visa"), "title");
        putTitlesAndSummaries(out, doc.path("titlesAndSummaries"));
        if (text != null && !text.isEmpty()) {
            out.putAll(zones(text, doc.path("zones")));
        }
        return out;
    }

    /**
     * The text cut by zone: each zone gets its segments (joined by a blank line when it has several), the rest
     * of the text goes to {@code hors_zone}. Offsets outside the text are clipped; overlapping segments are
     * kept in each zone but counted once for {@code hors_zone}.
     */
    static Map<String, String> zones(String text, JsonNode zones) {
        Map<String, String> out = new HashMap<>();
        boolean[] covered = new boolean[text.length()];
        for (String zone : ZONES) {
            List<String> parts = new ArrayList<>();
            for (JsonNode seg : zones.path(zone)) {
                int start = clip(seg.path("start").asInt(0), text.length());
                int end = clip(seg.path("end").asInt(0), text.length());
                if (end > start) {
                    parts.add(text.substring(start, end).strip());
                    java.util.Arrays.fill(covered, start, end, true);
                }
            }
            if (!parts.isEmpty()) {
                out.put(zone, String.join("\n\n", parts));
            }
        }
        String rest = outside(text, covered);
        if (!rest.isEmpty()) {
            out.put(OUTSIDE, rest);
        }
        return out;
    }

    /** Publication rank for sort=scorepub: b (Bulletin) 4 > r (Rapport) 3 > l (Lettre) 2 > c (communiqué) 1 > 0. */
    static int pubRank(Iterable<?> publication) {
        int rank = 0;
        for (Object p : publication) {
            String v = String.valueOf(p).strip().toLowerCase(Locale.ROOT);
            rank = Math.max(rank, switch (v) {
                case "b" -> 4;
                case "r" -> 3;
                case "l" -> 2;
                case "c" -> 1;
                default -> 0;
            });
        }
        return rank;
    }

    /** The digits of the decision's numbers (number and numbers), distinct, non-empty. */
    static List<String> numberDigits(Object number, Object numbers) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        List<Object> all = new ArrayList<>();
        if (number != null) {
            all.add(number);
        }
        if (numbers instanceof List<?> l) {
            all.addAll(l);
        }
        for (Object n : all) {
            String d = String.valueOf(n).replaceAll("\\D", "");
            if (!d.isEmpty()) {
                out.add(d);
            }
        }
        return List.copyOf(out);
    }

    private static int clip(int offset, int length) {
        return Math.max(0, Math.min(offset, length));
    }

    /** The characters no zone covers, as one string (runs separated by a blank line). */
    private static String outside(String text, boolean[] covered) {
        StringBuilder rest = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            if (covered[i]) {
                i++;
                continue;
            }
            int j = i;
            while (j < text.length() && !covered[j]) {
                j++;
            }
            String run = text.substring(i, j).strip();
            if (!run.isEmpty()) {
                rest.append(rest.isEmpty() ? "" : "\n\n").append(run);
            }
            i = j;
        }
        return rest.toString();
    }

    /** A list of objects' {@code field} (HTML removed: visas carry Légifrance links) as one text, if any. */
    private static void putTexts(Map<String, Object> out, String name, JsonNode list, String field) {
        List<String> texts = new ArrayList<>();
        for (JsonNode n : list) {
            // as JUDILIBRE indexes it: the raw title, Légifrance links included (their URL tokens lengthen the
            // field and lower its score, which the live ranking shows; checked 2026-12-24: « tab_selection »
            // matches 66 548 visas live)
            String t = n.path(field).asString("");
            if (!t.isBlank()) {
                texts.add(t);
            }
        }
        if (!texts.isEmpty()) {
            out.put(name, texts);
        }
    }

    /** Every title and summary of the decision's headnotes, in order, as a list of texts. */
    private static void putTitlesAndSummaries(Map<String, Object> out, JsonNode list) {
        Map<Integer, String> texts = new TreeMap<>();
        int i = 0;
        for (JsonNode ts : list) {
            List<String> parts = new ArrayList<>();
            ts.path("titles").forEach(t -> parts.add(t.asString("")));
            String summary = Jsoup.parse(ts.path("summary").asString("")).text();
            if (!summary.isBlank()) {
                parts.add(summary);
            }
            String joined = String.join(" — ", parts.stream().filter(s -> !s.isBlank()).toList());
            if (!joined.isEmpty()) {
                texts.put(i++, joined);
            }
        }
        if (!texts.isEmpty()) {
            out.put("titlesAndSummaries", List.copyOf(texts.values()));
        }
    }
}
