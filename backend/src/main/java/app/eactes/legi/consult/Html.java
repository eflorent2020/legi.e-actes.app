package app.eactes.legi.consult;

import java.util.regex.Pattern;

import org.jsoup.parser.Parser;

/**
 * DILA HTML as the live API serves it (measured on the PISTE references). At the top level (outside any
 * element), newlines are removed and {@code <br/>} becomes {@code <p></p>}; inside elements only the newline
 * right before a {@code <br/>} is removed, the rest is kept as published. The plain-text variant replaces each run of tags, with the whitespace around it, by one space,
 * keeps the other whitespace, decodes entities and trims.
 */
final class Html {

    private static final Pattern TAG_RUNS = Pattern.compile("\\s*(?:<[^>]*>\\s*)+");

    private Html() {
    }

    static String html(String dila) {
        if (dila == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(dila.length());
        int depth = 0;
        int i = 0;
        while (i < dila.length()) {
            char c = dila.charAt(i);
            if (c == '<') {
                int end = dila.indexOf('>', i);
                if (end < 0) {
                    out.append(dila, i, dila.length());
                    break;
                }
                String tag = dila.substring(i, end + 1);
                boolean closing = tag.startsWith("</");
                boolean selfClosing = tag.endsWith("/>");
                if (depth == 0 && !closing && tag.matches("<br\\s*/?>")) {
                    out.append("<p></p>");
                } else {
                    out.append(tag);
                    if (closing) {
                        depth = Math.max(0, depth - 1);
                    } else if (!selfClosing) {
                        depth++;
                    }
                }
                i = end + 1;
            } else {
                boolean beforeBr = c == '\n' && dila.startsWith("<br", i + 1);
                if (!(c == '\n' && (depth == 0 || beforeBr))) {
                    out.append(c);
                }
                i++;
            }
        }
        return out.toString();
    }

    static String text(String dila) {
        if (dila == null) {
            return "";
        }
        return Parser.unescapeEntities(TAG_RUNS.matcher(html(dila)).replaceAll(" "), false).strip();
    }
}
