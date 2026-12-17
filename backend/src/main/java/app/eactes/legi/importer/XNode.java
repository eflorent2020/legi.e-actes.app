package app.eactes.legi.importer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Light XML element: enough to read one LEGI document (a few KB to a few hundred KB) after parsing. */
final class XNode {

    final String name;
    final Map<String, String> attrs = new LinkedHashMap<>();
    final List<XNode> children = new ArrayList<>();
    final StringBuilder text = new StringBuilder();
    /** For CONTENU elements only: the inner markup (HTML) verbatim, children are not built. */
    String raw;

    XNode(String name) {
        this.name = name;
    }

    XNode child(String name) {
        for (XNode c : children) {
            if (c.name.equals(name)) {
                return c;
            }
        }
        return null;
    }

    List<XNode> all(String name) {
        List<XNode> out = new ArrayList<>();
        for (XNode c : children) {
            if (c.name.equals(name)) {
                out.add(c);
            }
        }
        return out;
    }

    /** Descends a path of child names; null when any step is missing. */
    XNode at(String... path) {
        XNode n = this;
        for (String p : path) {
            n = n.child(p);
            if (n == null) {
                return null;
            }
        }
        return n;
    }

    /** Trimmed text of the element at path, null when missing or empty. */
    String text(String... path) {
        XNode n = at(path);
        return n == null ? null : blankToNull(n.text.toString());
    }

    String attr(String name) {
        return blankToNull(attrs.get(name));
    }

    /** Inner HTML of {@code <path>/CONTENU}, null when missing or empty. */
    String html(String... path) {
        XNode n = at(path);
        XNode contenu = n == null ? null : n.child("CONTENU");
        return contenu == null ? null : blankToNull(contenu.raw);
    }

    static String blankToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.strip();
        return t.isEmpty() ? null : t;
    }
}
