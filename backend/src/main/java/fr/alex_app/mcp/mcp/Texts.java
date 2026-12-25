package fr.alex_app.mcp.mcp;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.regex.Pattern;

import org.jsoup.parser.Parser;

import tools.jackson.databind.JsonNode;

/**
 * Texte renvoyé à l'assistant : HTML retiré, surlignage, découpage des textes longs en tranches, dates.
 * Port des fonctions src/mcp/text.ts (plugin Obsidian e-actes) ; la décodification des entités HTML est
 * faite par jsoup (déjà à la dependencies du backend) plutôt que par une table d'entités. Pures, testées.
 */
public final class Texts {

    /** Taille maximale d'une tranche de texte renvoyée en fois (caractères). */
    public static final int MAX_CHUNK = 20_000;

    private static final Pattern BR = Pattern.compile("(?i)<\\s*br\\s*/?>");
    private static final Pattern BLOCK_CLOSE = Pattern.compile("(?i)</\\s*(p|div|li|tr|h[1-6]|blockquote)\\s*>");
    private static final Pattern TAGS = Pattern.compile("<[^>]*>");
    private static final Pattern SPACES = Pattern.compile("[ \\t\\u00A0]+");
    private static final Pattern AROUND_NEWLINE = Pattern.compile(" *\\n *");
    private static final Pattern MARK_OPEN = Pattern.compile("(?i)<\\s*(em|mark)\\s*>");
    private static final Pattern MARK_CLOSE = Pattern.compile("(?i)</\\s*(em|mark)\\s*>");

    private Texts() {
    }

    /** Texte brut à partir d'un fragment HTML (balises retirées, entités décodées, blancs normalisés). */
    public static String stripHtml(String html) {
        if (html == null) {
            return "";
        }
        String s = Parser.unescapeEntities(
                TAGS.matcher(BLOCK_CLOSE.matcher(BR.matcher(html).replaceAll("\n")).replaceAll("\n")).replaceAll(""),
                false);
        return AROUND_NEWLINE.matcher(SPACES.matcher(s).replaceAll(" ")).replaceAll("\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    /** Extrait de recherche : surlignage (&lt;em&gt;, &lt;mark&gt;) rendu en **gras**, le reste du HTML retiré. */
    public static String highlight(String html) {
        return stripHtml(MARK_CLOSE.matcher(MARK_OPEN.matcher(html).replaceAll("**")).replaceAll("**"));
    }

    /**
     * Tranche d'un texte long à partir de {@code start} (caractères). Coupe de préférence à une fin de ligne
     * et indique comment demander la suite (paramètre {@code debut}).
     */
    public static String chunk(String text, int start) {
        return chunk(text, start, MAX_CHUNK);
    }

    public static String chunk(String text, int start, int max) {
        int from = Math.max(0, Math.min(start, text.length()));
        if (from == 0 && text.length() <= max) {
            return text;
        }
        int to = Math.min(text.length(), from + max);
        if (to < text.length()) {
            int nl = text.lastIndexOf('\n', to);
            if (nl > from + max / 2) {
                to = nl + 1;
            }
        }
        String head = from > 0 ? "[… suite, caractères " + from + " à " + to + " sur " + text.length() + "]\n" : "";
        String tail = to < text.length() ? "\n[… texte tronqué : " + (text.length() - to)
                + " caractères restants. Pour la suite, rappeler l'outil avec debut=" + to + ".]" : "";
        return head + text.substring(from, to) + tail;
    }

    /** Durée lisible, en français, d'un nombre de secondes (« 4 h 10 min », « 45 s »). */
    public static String humanDelay(long seconds) {
        long s = Math.max(0, Math.round(seconds));
        if (s < 60) {
            return s + " s";
        }
        long h = s / 3600;
        long m = Math.round((s % 3600) / 60.0);
        if (h == 0) {
            return m + " min";
        }
        return m == 0 ? h + " h" : h + " h " + m + " min";
    }

    /** Date d'un champ de réponse : millisecondes depuis l'époque ou texte ISO — AAAA-MM-JJ ("" si absent). */
    public static String fmtDate(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        if (node.isNumber()) {
            return LocalDate.ofInstant(Instant.ofEpochMilli(node.asLong()), ZoneOffset.UTC).toString();
        }
        String s = node.asString("");
        return s.length() >= 10 ? s.substring(0, 10) : s;
    }

    /** Date du jour AAAA-MM-JJ : version des textes consultés par défaut. */
    public static String todayIso() {
        return LocalDate.now().toString();
    }
}
