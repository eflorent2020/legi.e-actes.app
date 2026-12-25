package fr.alex_app.mcp.consult;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The text answer of consult/legiPart, lawDecree, code, code/tableMatieres, legi/tableMatieres and
 * getCodeWithAncienId: a header from the text's version row plus its STRUCTURE as a section/article
 * tree. Flavors measured on the PISTE references of the same name:
 * <ul>
 * <li>legiPart/lawDecree ({@link Traversal#AT_DATE}): the links that were in place at the consulted
 *     date — started, and not ended yet unless abrogated (abrogated articles and their sections
 *     stay) — with sections pruned when no article survives under them. A link still open at the
 *     date shows VIGUEUR whatever DILA records for today. Full article nodes.</li>
 * <li>code/tableMatieres ({@link Traversal#FULL_TREE}): the whole structure — every link except the
 *     MODIFIE* ones DILA supersedes — sections with their ISO validity dates, minimal article
 *     nodes; {@code code} fills the articles of the consulted section (sctCid) and flags it
 *     sectionConsultee.</li>
 * <li>getCodeWithAncienId ({@link Traversal#VIGUEUR}): the chronicle flavor — only the VIGUEUR
 *     links, articles ordered by their link start then id, no modificator metadata, and the real
 *     multipleVersions flag.</li>
 * </ul>
 * PISTE's own list order in the AT_DATE tree is internal (indexing batches) and is not reproduced;
 * compare.py matches the sections/articles lists by id.
 */
@Component
class TextView {

    enum Traversal { AT_DATE, FULL_TREE, VIGUEUR }

    enum ArticleFlavor { LODA, CODE_CONSULTED, CHRONICLE, MIN }

    /**
     * The header style: LODA fills the HTML fields (legiPart/lawDecree, empty as ""), STRUCTURE
     * leaves them null and reports the row state (code, tableMatieres), CHRONICLE is the
     * ancien-id flavor (empty as "", no version interval).
     */
    enum Header { LODA, STRUCTURE, CHRONICLE }

    /** Everything the header needs beyond the row itself, computed by {@link TextService}. */
    record Version(Header header, LocalDate at, LocalDate intervalStart, LocalDate intervalEnd,
            LocalDate jurisDate, boolean abroge) {

        boolean chronicle() {
            return header == Header.CHRONICLE;
        }
    }

    private static final DateTimeFormatter LABEL_FR = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH);
    private static final DateTimeFormatter ID_SUFFIX = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final LegiData data;
    private final ObjectMapper json;

    TextView(LegiData data, ObjectMapper json) {
        this.data = data;
        this.json = json;
    }

    ObjectNode text(Map<String, Object> row, Version v, Traversal traversal, ArticleFlavor flavor,
            String sctCid, boolean pdf) {
        ObjectNode o = header(row, v, pdf);
        tree(row, traversal, v, flavor, sctCid, (ArrayNode) o.get("sections"), (ArrayNode) o.get("articles"));
        return o;
    }

    private ObjectNode header(Map<String, Object> row, Version v, boolean pdf) {
        String id = (String) row.get("id");
        ObjectNode o = Piste.object();
        o.put("executionTime", 0);
        o.put("dereferenced", false);
        o.put("id", v.chronicle() || v.intervalStart() == null ? (String) row.get("cid")
                : id + "_" + ID_SUFFIX.format(v.intervalStart()));
        o.putNull("idConteneur");
        o.put("cid", (String) row.get("cid"));
        String titrefull = (String) row.get("titrefull");
        o.put("title", titrefull == null || titrefull.isBlank() ? (String) row.get("titre") : titrefull);
        o.put("nor", emptyToNull((String) row.get("nor")));
        o.putNull("eli");
        o.putNull("alias");
        o.put("jorfText", emptyToNull((String) row.get("origine_publi")));
        o.put("jurisState", v.abroge() ? "Abrogé" : "Vigueur");
        boolean structured = v.header() == Header.STRUCTURE;
        o.put("visa", structured ? null : headerHtml((String) row.get("visas"), v));
        o.put("modifDate", iso(ArticleView.date(row.get("derniere_modification"))));
        o.put("jurisDate", iso(v.jurisDate()));
        if (v.chronicle()) {
            o.putNull("dateDebutVersion");
            o.putNull("dateFinVersion");
        } else {
            o.put("dateDebutVersion", iso(v.intervalStart()));
            o.put("dateFinVersion", iso(v.intervalEnd()));
        }
        o.put("signers", structured ? null : headerHtml((String) row.get("signataires"), v));
        o.put("prepWork", structured ? null : headerHtml((String) row.get("tp"), v));
        LocalDate parution = Publication.date(row);
        if (parution == null) {
            o.putNull("dateParution");
        } else {
            o.put("dateParution", Piste.ms(parution));
        }
        LocalDate dateTexte = ArticleView.date(row.get("date_texte"));
        if (v.chronicle() && dateTexte != null) {
            o.put("dateTexte", Piste.ms(dateTexte));
        } else {
            o.putNull("dateTexte");
        }
        o.put("numParution", emptyToNull((String) row.get("num_parution")));
        o.putNull("notice");
        o.put("nota", structured ? null : headerHtml((String) row.get("nota"), v));
        o.putNull("inap");
        o.put("textNumber", v.chronicle() ? "0" : null);
        o.put("textAbroge", v.abroge());
        o.put("etat", structured ? (String) row.get("etat") : null);
        o.putArray("dossiersLegislatifs");
        o.put("nature", (String) row.get("nature"));
        o.putNull("resume");
        o.putNull("rectificatif");
        o.putArray("motsCles");
        // PISTE enriches with its own appellation database ("loi informatique et libertés"…): not in
        // the DILA LEGI dump (compare.py classifies the gap as KNOWN).
        o.putArray("appellations");
        o.putArray("liens");
        o.putNull("observations");
        o.putArray("sections");
        o.putArray("articles");
        o.putNull("pagePdf");
        if (pdf) {
            o.put("fileName", id + ".pdf");
            // the size of the PDF PISTE generates on the fly: not derivable (KNOWN gap in compare.py)
            o.putNull("fileSize");
            o.put("filePath", archivePath(id));
        } else {
            o.putNull("fileName");
            o.putNull("fileSize");
            o.putNull("filePath");
        }
        return o;
    }

    static boolean abroge(Map<String, Object> row, LocalDate at) {
        LocalDate fin = ArticleView.date(row.get("date_fin"));
        return "ABROGE".equals(row.get("etat")) && fin != null && !Piste.END.equals(fin)
                && at != null && !at.isBefore(fin);
    }

    /** '/LEGI/TEXT/00/00/06/07/06/66/LEGITEXT000006070666/LEGITEXT000006070666.pdf' */
    static String archivePath(String id) {
        String digits = id.replaceAll("\\D", "");
        StringBuilder out = new StringBuilder("/LEGI/TEXT");
        for (int i = 0; i + 2 <= digits.length(); i += 2) {
            out.append('/').append(digits, i, i + 2);
        }
        return out.append('/').append(id).append('/').append(id).append(".pdf").toString();
    }

    private static String headerHtml(String raw, Version v) {
        if (raw == null || raw.isBlank()) {
            return "";   // the LODA and chronicle flavors answer "" for an empty field
        }
        return Html.header(raw);
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String iso(LocalDate d) {
        return d == null ? null : d.toString();
    }

    // --- the tree ---------------------------------------------------------------------------------

    /** One article node waiting for its document row (every flavor except MIN enriches the cid). */
    private record Enrich(ObjectNode node, Map<String, Object> link, ArticleFlavor flavor,
            List<String> pathIds, List<String> pathTitles) {
    }

    private void tree(Map<String, Object> row, Traversal traversal, Version v, ArticleFlavor flavor,
            String sctCid, ArrayNode sectionsOut, ArrayNode articlesOut) {
        // BFS: one children query per level, links kept per parent, in document order.
        String root = (String) row.get("id");
        Map<String, List<Map<String, Object>>> kept = new LinkedHashMap<>();
        List<String> level = List.of(root);
        while (!level.isEmpty()) {
            Map<String, List<Map<String, Object>>> children = data.structureChildrenOf(level);
            List<String> next = new ArrayList<>();
            for (String parentId : level) {
                List<Map<String, Object>> keep = new ArrayList<>();
                for (Map<String, Object> link : children.getOrDefault(parentId, List.of())) {
                    if (!keep(link, traversal, v.at())) {
                        continue;
                    }
                    keep.add(link);
                    if ("S".equals(String.valueOf(link.get("kind")).trim())) {
                        next.add((String) link.get("id"));
                    }
                }
                kept.put(parentId, keep);
            }
            level = next;
        }
        if (traversal == Traversal.VIGUEUR) {
            // the chronicle flavor orders articles by their link start, then id (measured on ABA)
            for (List<Map<String, Object>> links : kept.values()) {
                links.sort(Comparator.comparing((Map<String, Object> l) -> ArticleView.date(l.get("debut")),
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(l -> (String) l.get("id"), Comparator.reverseOrder()));
            }
        }
        List<Enrich> enrich = new ArrayList<>();
        emit(root, kept, traversal, v, flavor, sctCid, sectionsOut, articlesOut, List.of(), List.of(), false,
                enrich);
        if (!enrich.isEmpty()) {
            enrich(enrich, v);
        }
    }

    /**
     * AT_DATE: started, and not ended yet unless abrogated (a MODIFIE link still open is the
     * current version). FULL_TREE: started, never the superseded MODIFIE* links; sections keep
     * their ended ABROGE/TRANSFERE links, articles only the ABROGE ones (measured on the loi 78-17
     * tableMatieres: 133 VIGUEUR + 54 ABROGE, no TRANSFERE, no future version). VIGUEUR: in force.
     */
    private static boolean keep(Map<String, Object> link, Traversal traversal, LocalDate at) {
        String etat = (String) link.get("etat");
        if (traversal == Traversal.VIGUEUR) {
            return "VIGUEUR".equals(etat);
        }
        LocalDate debut = ArticleView.date(link.get("debut"));
        if (debut == null || debut.isAfter(at)) {
            return false;
        }
        LocalDate fin = ArticleView.date(link.get("fin"));
        boolean openOrAbroge = "ABROGE".equals(etat) || (fin != null && fin.isAfter(at));
        if (traversal == Traversal.FULL_TREE) {
            if (etat != null && etat.startsWith("MODIFIE")) {
                return false;
            }
            boolean article = "A".equals(String.valueOf(link.get("kind")).trim());
            return !article || openOrAbroge;
        }
        return openOrAbroge;
    }

    /** Emits one parent's kept links; returns the number of articles below it (AT_DATE pruning). */
    private int emit(String parentId, Map<String, List<Map<String, Object>>> kept, Traversal traversal,
            Version v, ArticleFlavor flavor, String sctCid, ArrayNode sectionsOut, ArrayNode articlesOut,
            List<String> pathIds, List<String> pathTitles, boolean inConsulted, List<Enrich> enrich) {
        int articles = 0;
        for (Map<String, Object> link : kept.getOrDefault(parentId, List.of())) {
            String id = (String) link.get("id");
            if ("S".equals(String.valueOf(link.get("kind")).trim())) {
                boolean consulted = traversal == Traversal.FULL_TREE && sctCid != null
                        && (sctCid.equals(id) || sctCid.equals(link.get("cid")));
                ObjectNode sn = sectionNode(link, traversal, v, consulted);
                int below = emit(id, kept, traversal, v, flavor, sctCid,
                        (ArrayNode) sn.get("sections"), (ArrayNode) sn.get("articles"),
                        append(pathIds, id), append(pathTitles, (String) link.get("titre")), consulted, enrich);
                if (traversal == Traversal.AT_DATE && below == 0) {
                    continue;   // a section whose articles all predate or outlived the date: pruned
                }
                sectionsOut.add(sn);
                articles += below;
            } else {
                ObjectNode an = articleNode(link, traversal, v);
                articlesOut.add(an);
                articles++;
                ArticleFlavor f = flavor == ArticleFlavor.MIN && inConsulted
                        ? ArticleFlavor.CODE_CONSULTED
                        : flavor;
                enrich.add(new Enrich(an, link, f, pathIds, pathTitles));
            }
        }
        return articles;
    }

    private ObjectNode sectionNode(Map<String, Object> link, Traversal traversal, Version v, boolean consulted) {
        ObjectNode n = Piste.object();
        n.put("executionTime", 0);
        n.put("dereferenced", false);
        n.put("id", (String) link.get("id"));
        n.put("cid", link.get("cid") == null ? (String) link.get("id") : (String) link.get("cid"));
        n.putNull("intOrdre");
        n.put("etat", displayEtat(link, v.at()));
        n.put("title", (String) link.get("titre"));
        n.putNull("dateModif");
        if (traversal == Traversal.FULL_TREE) {
            n.put("dateDebut", iso(ArticleView.date(link.get("debut"))));
            n.put("dateFin", iso(ArticleView.date(link.get("fin"))));
        } else {
            n.putNull("dateDebut");
            n.putNull("dateFin");
        }
        n.put("sectionConsultee", consulted);
        n.putArray("sections");
        n.putArray("articles");
        n.putNull("commentaire");
        n.putNull("renvoi");
        n.putNull("renvoiNum");
        n.putNull("notaHtml");
        n.putNull("notaSectionsAafficher");
        return n;
    }

    /** A link still open at the consulted date was in force then, whatever DILA records today
     * (ABROGE_DIFF deferred abrogations show VIGUEUR until the date passes). */
    private static String displayEtat(Map<String, Object> link, LocalDate at) {
        LocalDate fin = ArticleView.date(link.get("fin"));
        return fin != null && fin.isAfter(at) ? "VIGUEUR" : (String) link.get("etat");
    }

    /** The link-only node (the minimal flavor, and the skeleton the others enrich). */
    private ObjectNode articleNode(Map<String, Object> link, Traversal traversal, Version v) {
        ObjectNode n = Piste.object();
        n.put("executionTime", 0);
        n.put("dereferenced", false);
        n.put("id", (String) link.get("id"));
        n.put("cid", link.get("cid") == null ? (String) link.get("id") : (String) link.get("cid"));
        n.putNull("intOrdre");
        n.put("etat", displayEtat(link, v.at()));
        n.put("num", (String) link.get("num"));
        n.putNull("path");
        n.putNull("pathTitle");
        n.putNull("content");
        n.putNull("nota");
        n.put("comporteLiens", false);
        n.put("comporteLiensSP", false);
        n.putNull("modificatorTitle");
        n.putNull("modificatorCid");
        n.putNull("modificatorDate");
        n.putNull("articleVersion");
        n.putNull("type");
        n.putArray("lstLienModification");
        n.putArray("lstLienCitation");
        n.putNull("conditionDiffere");
        n.putNull("historique");
        n.putNull("surtitre");
        n.putNull("renvoi");
        n.putNull("versionLabel");
        n.putNull("infosComplementaires");
        n.putNull("infosComplementairesHtml");
        n.putNull("infosRestructurationBranche");
        n.putNull("infosRestructurationBrancheHtml");
        n.putNull("dateDebut");
        n.putNull("dateFin");
        n.putNull("notaSectionsAafficher");
        // the version trees say false even for articles with several versions (measured on legiPart)
        n.put("multipleVersions", false);
        return n;
    }

    /** Fills the article nodes from the article documents, LIENS and linked texts. */
    private void enrich(List<Enrich> items, Version v) {
        // minimal nodes (a whole code's tableMatieres: 20k+ articles) only need the chronicle cid —
        // pulling their documents would load the full text of the code for nothing
        List<Enrich> minimal = new ArrayList<>();
        List<Enrich> full = new ArrayList<>();
        for (Enrich e : items) {
            (e.flavor() == ArticleFlavor.MIN ? minimal : full).add(e);
        }
        if (!minimal.isEmpty()) {
            Set<String> minIds = new LinkedHashSet<>();
            minimal.forEach(e -> minIds.add((String) e.link().get("id")));
            Map<String, String> chronicles = data.articleChronicles(minIds);
            for (Enrich e : minimal) {
                String cid = chronicles.get((String) e.link().get("id"));
                if (cid != null) {
                    e.node().put("cid", cid);
                }
            }
        }
        if (full.isEmpty()) {
            return;
        }
        Set<String> ids = new LinkedHashSet<>();
        full.forEach(e -> ids.add((String) e.link().get("id")));
        Map<String, Map<String, Object>> articles = data.articlesById(ids);
        Map<String, List<Map<String, Object>>> liens = data.liensBySource(ids);
        // parallel to full: the record keys carry ObjectNodes whose structural hash changes as we
        // fill them, so they must not key a map used after mutation
        List<List<Map<String, Object>>> rows = new ArrayList<>(full.size());
        Set<String> targets = new LinkedHashSet<>();
        Set<String> textes = new LinkedHashSet<>();
        for (Enrich e : full) {
            Map<String, Object> a = articles.get((String) e.link().get("id"));
            List<Map<String, Object>> own = new ArrayList<>();
            if (a != null) {
                for (Map<String, Object> r : liens.getOrDefault((String) e.link().get("id"), List.of())) {
                    if (Objects.equals(r.get("source_fond"), a.get("fond"))
                            && Objects.equals(r.get("source_dir"), a.get("texte_dir"))) {
                        own.add(r);
                    }
                }
            }
            rows.add(own);
            for (Map<String, Object> r : own) {
                if (ArticleView.MODIFICATIONS.contains((String) r.get("typelien"))) {
                    if (r.get("id") != null) {
                        targets.add((String) r.get("id"));
                    }
                    if (r.get("cidtexte") != null) {
                        textes.add((String) r.get("cidtexte"));
                    }
                }
            }
        }
        Map<String, Map<String, Object>> targetRows = targets.isEmpty() ? Map.of() : data.articlesById(targets);
        Map<String, Map<String, Object>> texteRows = textes.isEmpty() ? Map.of() : data.texteByCid(textes);
        Map<String, LocalDate> debuts = new HashMap<>();
        targetRows.forEach((id, t) -> debuts.put(id, ArticleView.date(t.get("date_debut"))));
        for (int i = 0; i < full.size(); i++) {
            Enrich e = full.get(i);
            Map<String, Object> a = articles.get((String) e.link().get("id"));
            ObjectNode n = e.node();
            if (a == null) {
                continue;   // the article document is not in the dataset: the link-only node stays
            }
            JsonNode versions = json.readTree(String.valueOf(a.get("versions")));
            // PISTE reports the chronicle: the cid is the first version's id
            String first = versions.isEmpty() ? null : versions.get(0).path("id").asString(null);
            if (first != null) {
                n.put("cid", first);
            }
            List<Map<String, Object>> own = rows.get(i);
            List<Map<String, Object>> mods = new ArrayList<>();
            for (Map<String, Object> r : own) {
                if (ArticleView.MODIFICATIONS.contains((String) r.get("typelien"))) {
                    mods.add(r);
                }
            }
            // DILA's document order, unsorted: PISTE's list follows the LIENS of the XML (the
            // chronological sort of the article view does NOT hold here — measured on the
            // abrogated articles of loi 78-17, whose ABROGATION link comes first in the file)
            n.put("content", Html.tree((String) a.get("bloc_textuel")));
            n.put("nota", Html.tree((String) a.get("nota")));
            // "carries links" means citation links (measured on the code articles: an article with
            // only CODIFICATION/CREATION links answers false)
            boolean citations = false;
            for (Map<String, Object> r : own) {
                if ("CITATION".equals(r.get("typelien"))) {
                    citations = true;
                    break;
                }
            }
            n.put("comporteLiens", citations);
            n.put("articleVersion", (ArticleView.versionIndex(versions, (String) e.link().get("id")) + 1) + ".0");
            LocalDate debut = ArticleView.date(a.get("date_debut"));
            LocalDate fin = ArticleView.date(a.get("date_fin"));
            if (debut != null) {
                n.put("dateDebut", Piste.ms(debut));
            }
            if (fin != null) {
                n.put("dateFin", Piste.ms(fin));
            }
            if (e.flavor() == ArticleFlavor.CHRONICLE) {
                n.put("multipleVersions", versions.size() > 1);
            }
            ArrayNode lm = (ArrayNode) n.get("lstLienModification");
            mods.forEach(m -> lm.add(ArticleView.modification(m, debuts, texteRows)));
            if (e.flavor() == ArticleFlavor.LODA || e.flavor() == ArticleFlavor.CHRONICLE) {
                n.put("type", (String) a.get("type"));
                n.put("path", "/" + String.join("/", append(e.pathIds(), (String) e.link().get("id"))));
                ArrayNode titles = n.putArray("pathTitle");
                e.pathTitles().forEach(titles::add);
            }
            if (e.flavor() == ArticleFlavor.LODA) {
                // the modification that took effect last (the first entry at the latest target
                // start, on ties): PISTE dates it the day after that start, open end included
                // (2999-01-01 → 2999-01-02). One undated entry (an ABROGATION without target…)
                // blanks the whole metadata (measured on the abrogated articles of loi 78-17).
                JsonNode best = null;
                String bestCible = null;
                for (JsonNode m : lm) {
                    String c = m.path("dateDebutCible").asString(null);
                    if (c == null) {
                        best = null;
                        break;
                    }
                    if (bestCible == null || c.compareTo(bestCible) > 0) {
                        bestCible = c;
                        best = m;
                    }
                }
                if (best != null) {
                    n.put("modificatorTitle", best.path("textTitle").asString(null));
                    n.put("modificatorCid", best.path("textCid").asString(null));
                    n.put("modificatorDate", LocalDate.parse(bestCible).plusDays(1).toString());
                }
            }
            if (e.flavor() == ArticleFlavor.CODE_CONSULTED && debut != null) {
                n.put("versionLabel", "Version en vigueur depuis le " + LABEL_FR.format(debut));
            }
        }
    }

    private static List<String> append(List<String> list, String value) {
        List<String> out = new ArrayList<>(list);
        out.add(value);
        return out;
    }
}
