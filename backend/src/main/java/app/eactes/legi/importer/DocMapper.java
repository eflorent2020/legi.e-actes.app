package app.eactes.legi.importer;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.ObjectMapper;

/** One parsed DILA document (LEGI or CAPP) -> rows of the target tables. Stateless and thread-safe. */
final class DocMapper {

    private final ObjectMapper json;

    DocMapper(ObjectMapper json) {
        this.json = json;
    }

    List<Row> rows(DilaPath path, XNode root, long runId) {
        return switch (path.kind()) {
            case ARTICLE -> article(path, root, runId);
            case SECTION_TA -> section(path, root, runId);
            case TEXTE_VERSION -> texteVersion(path, root, runId);
            case TEXTE_STRUCT -> texteStruct(path, root, runId);
            case ELI_VERSIONS -> eliVersions(path, root);
            case DECISION -> decision(path, root, runId);
            default -> List.of();
        };
    }

    /** TEXTE_JURI_JUDI: a court decision (CAPP dataset) — one row plus its LIENS. */
    private List<Row> decision(DilaPath p, XNode d, long runId) {
        XNode juri = d.at("META", "META_SPEC", "META_JURI");
        XNode judi = d.at("META", "META_SPEC", "META_JURI_JUDI");
        List<String> affaires = new ArrayList<>();
        XNode numeros = judi == null ? null : judi.child("NUMEROS_AFFAIRES");
        for (XNode n : children(numeros, "NUMERO_AFFAIRE")) {
            String v = XNode.blankToNull(n.text.toString());
            if (v != null) {
                affaires.add(v);
            }
        }
        if (affaires.isEmpty()) {
            String raw = numeros == null ? null : XNode.blankToNull(numeros.text.toString());
            if (raw != null) {
                for (String v : raw.split("[,;\\s]+")) {
                    if (!v.isBlank()) {
                        affaires.add(v.strip());
                    }
                }
            }
        }
        XNode bull = judi == null ? null : judi.child("PUBLI_BULL");
        Boolean publiBull = bull == null || bull.attr("publie") == null ? null
                : "oui".equalsIgnoreCase(bull.attr("publie"));
        List<Map<String, Object>> sommaire = new ArrayList<>();
        XNode som = d.at("TEXTE", "SOMMAIRE");
        for (XNode x : children(som, "SCT")) {
            sommaire.add(obj("kind", "SCT", "id", x.attr("ID"), "type", x.attr("TYPE"),
                    "texte", XNode.blankToNull(x.text.toString())));
        }
        for (XNode x : children(som, "ANA")) {
            sommaire.add(obj("kind", "ANA", "id", x.attr("ID"), "texte", XNode.blankToNull(x.text.toString())));
        }
        String id = id(p, d);
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(Table.DECISION, new Object[] {
                id, p.fond(), p.texteDir(),
                d.text("META", "META_COMMUN", "ANCIEN_ID"), d.text("META", "META_COMMUN", "ORIGINE"),
                d.text("META", "META_COMMUN", "URL"), d.text("META", "META_COMMUN", "NATURE"),
                text(juri, "TITRE"), date(text(juri, "DATE_DEC")), text(juri, "JURIDICTION"),
                text(juri, "NUMERO"), text(juri, "SOLUTION"), affaires.isEmpty() ? null : affaires, publiBull,
                text(judi, "FORMATION"), text(judi, "FORM_DEC_ATT"), date(text(judi, "DATE_DEC_ATT")),
                text(judi, "SIEGE_APPEL"), text(judi, "JURI_PREM"), text(judi, "LIEU_PREM"),
                text(judi, "DEMANDEUR"), text(judi, "DEFENDEUR"), text(judi, "PRESIDENT"),
                text(judi, "AVOCAT_GL"), text(judi, "AVOCATS"), text(judi, "RAPPORTEUR"),
                d.html("TEXTE", "BLOC_TEXTUEL"), write(sommaire), d.html("TEXTE", "CITATION_JP"), runId }));
        liens(rows, Table.DECISION_LIEN, id, p, d.child("LIENS"));
        return rows;
    }

    private List<Row> article(DilaPath p, XNode a, long runId) {
        XNode meta = a.at("META", "META_SPEC", "META_ARTICLE");
        List<Map<String, Object>> versions = new ArrayList<>();
        for (XNode v : children(a.child("VERSIONS"), "VERSION")) {
            XNode l = v.child("LIEN_ART");
            if (l != null) {
                versions.add(obj("etat", l.attr("etat"), "id", l.attr("id"), "num", l.attr("num"),
                        "debut", l.attr("debut"), "fin", l.attr("fin"), "origine", l.attr("origine")));
            }
        }
        XNode texte = a.at("CONTEXTE", "TEXTE");
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(Table.ARTICLE, new Object[] {
                id(p, a), p.fond(), p.texteDir(), a.text("META", "META_COMMUN", "NATURE"),
                a.text("META", "META_COMMUN", "ANCIEN_ID"), a.text("META", "META_COMMUN", "ORIGINE"),
                a.text("META", "META_COMMUN", "URL"), text(meta, "NUM"), text(meta, "ETAT"),
                date(text(meta, "DATE_DEBUT")), date(text(meta, "DATE_FIN")), text(meta, "TYPE"),
                texte == null ? null : texte.attr("cid"), contexte(texte), write(versions),
                a.html("BLOC_TEXTUEL"), a.html("NOTA"), runId }));
        liens(rows, Table.LIEN, id(p, a), p, a.child("LIENS"));
        return rows;
    }

    private List<Row> section(DilaPath p, XNode s, long runId) {
        XNode texte = s.at("CONTEXTE", "TEXTE");
        String id = s.text("ID") != null ? s.text("ID") : p.id();
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(Table.SECTION_TA, new Object[] {
                id, p.fond(), p.texteDir(), s.text("TITRE_TA"), s.text("COMMENTAIRE"),
                texte == null ? null : texte.attr("cid"), contexte(texte), runId }));
        structure(rows, id, p, s.child("STRUCTURE_TA"));
        return rows;
    }

    private List<Row> texteVersion(DilaPath p, XNode t, long runId) {
        XNode chr = t.at("META", "META_SPEC", "META_TEXTE_CHRONICLE");
        XNode ver = t.at("META", "META_SPEC", "META_TEXTE_VERSION");
        List<String> aVenir = new ArrayList<>();
        for (XNode v : children(chr == null ? null : chr.child("VERSIONS_A_VENIR"), "VERSION_A_VENIR")) {
            LocalDate d = date(XNode.blankToNull(v.text.toString()));
            if (d != null) {
                aVenir.add(d.toString());
            }
        }
        String id = id(p, t);
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(Table.TEXTE_VERSION, new Object[] {
                id, p.fond(), p.texteDir(), cid(chr, id), t.text("META", "META_COMMUN", "NATURE"),
                t.text("META", "META_COMMUN", "ANCIEN_ID"), t.text("META", "META_COMMUN", "ORIGINE"),
                t.text("META", "META_COMMUN", "URL"), text(chr, "NUM"), text(chr, "NUM_PARUTION"),
                integer(text(chr, "NUM_SEQUENCE")), text(chr, "NOR"), date(text(chr, "DATE_PUBLI")),
                date(text(chr, "DATE_TEXTE")), date(text(chr, "DERNIERE_MODIFICATION")), aVenir,
                text(chr, "ORIGINE_PUBLI"), text(chr, "PAGE_DEB_PUBLI"), text(chr, "PAGE_FIN_PUBLI"),
                text(ver, "TITRE"), text(ver, "TITREFULL"), text(ver, "ETAT"), date(text(ver, "DATE_DEBUT")),
                date(text(ver, "DATE_FIN")), text(ver, "AUTORITE"), text(ver, "MINISTERE"),
                t.html("VISAS"), t.html("SIGNATAIRES"), t.html("TP"), t.html("NOTA"), t.html("ABRO"),
                t.html("RECT"), runId }));
        liens(rows, Table.LIEN, id, p, ver == null ? null : ver.child("LIENS"));
        return rows;
    }

    private List<Row> texteStruct(DilaPath p, XNode t, long runId) {
        XNode chr = t.at("META", "META_SPEC", "META_TEXTE_CHRONICLE");
        List<Map<String, Object>> versions = new ArrayList<>();
        for (XNode v : children(t.child("VERSIONS"), "VERSION")) {
            XNode l = v.child("LIEN_TXT");
            if (l != null) {
                versions.add(obj("etat", v.attr("etat"), "id", l.attr("id"), "num", l.attr("num"),
                        "debut", l.attr("debut"), "fin", l.attr("fin")));
            }
        }
        String id = id(p, t);
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(Table.TEXTE_STRUCT, new Object[] {
                id, p.fond(), p.texteDir(), cid(chr, id), t.text("META", "META_COMMUN", "NATURE"),
                write(versions), runId }));
        structure(rows, id, p, t.child("STRUCT"));
        return rows;
    }

    private List<Row> eliVersions(DilaPath p, XNode versions) {
        if (versions.name.equals("ID")) {
            // /eli/jo/<y>/<m>/<d>: a Journal officiel issue, the file holds its container id only
            String id = XNode.blankToNull(versions.text.toString());
            return id == null ? List.of()
                    : List.of(new Row(Table.ELI_VERSION, new Object[] { p.eli(), 0, id, null, null, null }));
        }
        List<Row> rows = new ArrayList<>();
        int pos = 0;
        for (XNode v : versions.all("VERSION")) {
            rows.add(new Row(Table.ELI_VERSION, new Object[] {
                    p.eli(), pos++, v.attr("id"), date(v.attr("debut")), date(v.attr("fin")), v.attr("etat") }));
        }
        return rows;
    }

    /** LIEN_SECTION_TA (S) and LIEN_ART (A) children, in document order. */
    private static void structure(List<Row> rows, String parentId, DilaPath p, XNode container) {
        if (container == null) {
            return;
        }
        int pos = 0;
        for (XNode c : container.children) {
            if (c.name.equals("LIEN_SECTION_TA")) {
                rows.add(new Row(Table.STRUCTURE_ITEM, new Object[] {
                        parentId, p.fond(), p.texteDir(), pos++, "S", c.attr("id"), c.attr("cid"), null, integer(c.attr("niv")),
                        c.attr("etat"), date(c.attr("debut")), date(c.attr("fin")), null, c.attr("url"),
                        XNode.blankToNull(c.text.toString()) }));
            } else if (c.name.equals("LIEN_ART")) {
                rows.add(new Row(Table.STRUCTURE_ITEM, new Object[] {
                        parentId, p.fond(), p.texteDir(), pos++, "A", c.attr("id"), null, c.attr("num"), null, c.attr("etat"),
                        date(c.attr("debut")), date(c.attr("fin")), c.attr("origine"), null, null }));
            }
        }
    }

    private static void liens(List<Row> rows, Table table, String sourceId, DilaPath p, XNode liens) {
        int pos = 0;
        for (XNode l : children(liens, "LIEN")) {
            rows.add(new Row(table, new Object[] {
                    sourceId, p.fond(), p.texteDir(), pos++, l.attr("typelien"), l.attr("sens"), l.attr("id"), l.attr("cidtexte"),
                    l.attr("naturetexte"), l.attr("numtexte"), l.attr("nortexte"), date(l.attr("datesignatexte")),
                    l.attr("num"), XNode.blankToNull(l.text.toString()) }));
        }
    }

    /** CONTEXTE/TEXTE as {"cid", "nature", …, "titres": [...], "tm": [[level 1], [level 2], …]}. */
    private String contexte(XNode texte) {
        if (texte == null) {
            return "{}";
        }
        Map<String, Object> ctx = new LinkedHashMap<>();
        for (String a : List.of("cid", "nature", "num", "nor", "date_publi", "date_signature", "num_parution_jo",
                "autorite", "ministere")) {
            ctx.put(a, texte.attr(a));
        }
        List<Map<String, Object>> titres = new ArrayList<>();
        for (XNode t : texte.all("TITRE_TXT")) {
            titres.add(obj("id_txt", t.attr("id_txt"), "c_titre_court", t.attr("c_titre_court"),
                    "debut", t.attr("debut"), "fin", t.attr("fin"), "titre", XNode.blankToNull(t.text.toString())));
        }
        ctx.put("titres", titres);
        List<List<Map<String, Object>>> levels = new ArrayList<>();
        for (XNode tm = texte.child("TM"); tm != null; tm = tm.child("TM")) {
            List<Map<String, Object>> level = new ArrayList<>();
            for (XNode t : tm.all("TITRE_TM")) {
                level.add(obj("id", t.attr("id"), "debut", t.attr("debut"), "fin", t.attr("fin"),
                        "titre", XNode.blankToNull(t.text.toString())));
            }
            levels.add(level);
        }
        ctx.put("tm", levels);
        return write(ctx);
    }

    private static String id(DilaPath p, XNode root) {
        String id = root.text("META", "META_COMMUN", "ID");
        return id != null ? id : p.id();
    }

    private static String cid(XNode chronicle, String fallback) {
        String cid = text(chronicle, "CID");
        return cid != null ? cid : fallback;
    }

    private static String text(XNode n, String child) {
        return n == null ? null : n.text(child);
    }

    private static List<XNode> children(XNode n, String name) {
        return n == null ? List.of() : n.all(name);
    }

    /** ISO date; anything else (rare malformed values) becomes NULL rather than failing the import. */
    static LocalDate date(String s) {
        if (s == null || s.length() != 10) {
            return null;
        }
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Integer integer(String s) {
        if (s == null) {
            return null;
        }
        try {
            return Integer.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private String write(Object o) {
        return json.writeValueAsString(o);
    }
}
