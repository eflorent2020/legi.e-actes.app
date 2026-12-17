package app.eactes.legi.importer;

import java.io.ByteArrayInputStream;
import java.util.ArrayDeque;
import java.util.Deque;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Parses a LEGI document into an {@link XNode} tree with StAX. CONTENU elements (HTML of articles, visas,
 * notas…) are not built as nodes: their inner markup is re-serialized verbatim into {@link XNode#raw}, with
 * empty elements written as {@code <br/>} so the HTML stays as DILA published it. No DTD is read: the files
 * declare none and only use numeric character references.
 */
final class XmlReader {

    private static final XMLInputFactory FACTORY = XMLInputFactory.newFactory();

    static {
        FACTORY.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        FACTORY.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        FACTORY.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, false);
        FACTORY.setProperty(XMLInputFactory.IS_COALESCING, true);
    }

    private XmlReader() {
    }

    static XNode parse(byte[] xml) throws XMLStreamException {
        XMLStreamReader r = FACTORY.createXMLStreamReader(new ByteArrayInputStream(xml));
        try {
            Deque<XNode> stack = new ArrayDeque<>();
            XNode root = null;
            while (r.hasNext()) {
                switch (r.next()) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        XNode n = new XNode(r.getLocalName());
                        for (int i = 0; i < r.getAttributeCount(); i++) {
                            n.attrs.put(r.getAttributeLocalName(i), r.getAttributeValue(i));
                        }
                        if (stack.isEmpty()) {
                            root = n;
                        } else {
                            stack.peek().children.add(n);
                        }
                        if (n.name.equals("CONTENU")) {
                            n.raw = innerMarkup(r);   // consumes up to and including </CONTENU>
                        } else {
                            stack.push(n);
                        }
                    }
                    case XMLStreamConstants.END_ELEMENT -> stack.pop();
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                        if (!stack.isEmpty()) {
                            stack.peek().text.append(r.getText());
                        }
                    }
                    default -> {
                    }
                }
            }
            if (root == null) {
                throw new XMLStreamException("empty document");
            }
            return root;
        } finally {
            r.close();
        }
    }

    /** Serializes everything inside the current element, leaving the reader on its END_ELEMENT. */
    private static String innerMarkup(XMLStreamReader r) throws XMLStreamException {
        StringBuilder out = new StringBuilder();
        int depth = 0;
        boolean openTag = false;   // "<name attrs" written, ">" or "/>" not yet
        while (true) {
            int ev = r.next();
            if (ev == XMLStreamConstants.START_ELEMENT) {
                if (openTag) {
                    out.append('>');
                }
                out.append('<').append(r.getLocalName());
                for (int i = 0; i < r.getAttributeCount(); i++) {
                    out.append(' ').append(r.getAttributeLocalName(i)).append("=\"");
                    escape(out, r.getAttributeValue(i), true);
                    out.append('"');
                }
                openTag = true;
                depth++;
            } else if (ev == XMLStreamConstants.END_ELEMENT) {
                if (depth == 0) {
                    return out.toString();
                }
                if (openTag) {
                    out.append("/>");
                    openTag = false;
                } else {
                    out.append("</").append(r.getLocalName()).append('>');
                }
                depth--;
            } else if (ev == XMLStreamConstants.CHARACTERS || ev == XMLStreamConstants.CDATA
                    || ev == XMLStreamConstants.SPACE) {
                if (openTag) {
                    out.append('>');
                    openTag = false;
                }
                escape(out, r.getText(), false);
            }
        }
    }

    private static void escape(StringBuilder out, String s, boolean attr) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append(attr ? "&quot;" : "\"");
                case '\r' -> out.append("&#13;");
                default -> out.append(c);
            }
        }
    }
}
