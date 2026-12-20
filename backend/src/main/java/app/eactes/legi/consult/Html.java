package app.eactes.legi.consult;

import java.util.regex.Pattern;

import org.jsoup.parser.Parser;

/**
 * DILA HTML as the live API serves it (measured on the PISTE references). At the top level (outside any
 * element), newlines are removed and {@code <br/>} becomes {@code <p></p>}; inside elements only the newline
 * right before a {@code <br/>} is removed, the rest is kept as published. The plain-text variant replaces each run of tags, with the whitespace around it, by one space,
 * keeps the other whitespace, decodes entities and trims.
 *
 * <p>The text trees and headers deviate in two measured ways: {@link #tree} turns the newline before a
 * {@code <br/>} into {@code <p> } (article content of legiPart/code), and {@link #header} keeps a
 * depth-0 newline that follows a {@code <br/>} and is followed by text (signers), flattening
 * {@code <div>} blocks into one {@code <p>} whose inner paragraphs become {@code <br/>} lines.
 */
final class Html {

    private static final Pattern TAG_RUNS = Pattern.compile("\\s*(?:<[^>]*>\\s*)+");

    private Html() {
    }

    static String html(String dila) {
        return convert(dila, Mode.ARTICLE);
    }

    /** The article content of the text trees: "…<br/>\n<br/>…" → "…<br/><p> <br/>…". */
    static String tree(String dila) {
        return convert(dila, Mode.TREE);
    }

    /** The HTML fields of a text header (visa, signers, prepWork, nota). */
    static String header(String dila) {
        return convert(flattenDivs(dila), Mode.HEADER);
    }

    static String text(String dila) {
        if (dila == null) {
            return "";
        }
        return Parser.unescapeEntities(TAG_RUNS.matcher(html(dila)).replaceAll(" "), false).strip();
    }

    private enum Mode { ARTICLE, TREE, HEADER }

    /** The tree view re-serializes self-closing tags that carry attributes with a space:
     * {@code <br clear="none"/>} → {@code <br clear="none" />} (measured on the décret 2016-1967). */
    private static String spacedSelfClosing(String tag) {
        if (tag.endsWith("/>") && !tag.endsWith(" />") && tag.indexOf(' ') > 0) {
            return tag.substring(0, tag.length() - 2) + " />";
        }
        return tag;
    }

    private static String convert(String dila, Mode mode) {
        if (dila == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(dila.length());
        int depth = 0;
        int i = 0;
        boolean afterBr = false;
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
                boolean br = tag.matches("<br\\s*/?>");
                if (depth == 0 && !closing && br) {
                    out.append("<p></p>");
                } else {
                    out.append(mode == Mode.TREE ? spacedSelfClosing(tag) : tag);
                    if (closing) {
                        depth = Math.max(0, depth - 1);
                    } else if (!selfClosing) {
                        depth++;
                    }
                }
                afterBr = br && !closing;
                i = end + 1;
            } else {
                boolean beforeBr = c == '\n' && dila.startsWith("<br", i + 1);
                boolean drop;
                if (c != '\n') {
                    drop = false;
                } else if (mode == Mode.TREE && beforeBr && afterBr && depth > 0) {
                    // inside an element, a newline sandwiched between two <br/> becomes "<p> " in
                    // the tree view (measured on loi 78-17); at the top level it is removed
                    out.append("<p> ");
                    drop = true;
                } else if (mode == Mode.HEADER && !beforeBr && depth == 0) {
                    // kept only right after a <br/> and followed by text (not a tag, not the end)
                    drop = !(afterBr && i + 1 < dila.length() && dila.charAt(i + 1) != '<');
                } else {
                    drop = depth == 0 || beforeBr;
                }
                if (!drop) {
                    out.append(c);
                }
                if (c != ' ') {
                    afterBr = false;
                }
                i++;
            }
        }
        return out.toString();
    }

    /** {@code <div …>} blocks as PISTE serves them: the div becomes a {@code <p>} with the same
     * attributes, each inner paragraph a {@code <br/>} line, inner whitespace gone. */
    private static String flattenDivs(String raw) {
        if (raw == null || !raw.contains("<div")) {
            return raw;
        }
        StringBuilder out = new StringBuilder(raw.length());
        int divDepth = 0;
        int i = 0;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (c != '<') {
                int end = raw.indexOf('<', i);
                String text = raw.substring(i, end < 0 ? raw.length() : end);
                if (divDepth == 0 || !text.isBlank()) {
                    out.append(text);
                }
                i += text.length();
                continue;
            }
            int end = raw.indexOf('>', i);
            if (end < 0) {
                out.append(raw, i, raw.length());
                break;
            }
            String tag = raw.substring(i, end + 1);
            if (tag.startsWith("<div")) {
                divDepth++;
                out.append(tag.replaceFirst("^<div", "<p"));
            } else if (tag.startsWith("</div")) {
                divDepth = Math.max(0, divDepth - 1);
                out.append("</p>");
            } else if (divDepth > 0 && tag.matches("<p[^>]*>")) {
                out.append("<br/>");
            } else if (divDepth > 0 && tag.equals("</p>")) {
                // unwrapped: the line already opened with <br/>
            } else {
                out.append(tag);
            }
            i = end + 1;
        }
        return out.toString();
    }
}
