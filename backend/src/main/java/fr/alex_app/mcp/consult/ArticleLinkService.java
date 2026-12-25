package fr.alex_app.mcp.consult;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * consult/relatedLinksArticle, concordanceLinksArticle, sameNumArticle: the LIENS of an article
 * re-cut per endpoint (rules measured on the PISTE references of the same names).
 */
@Service
public class ArticleLinkService {

    private final LegiData data;

    ArticleLinkService(LegiData data) {
        this.data = data;
    }

    /**
     * {executionTime, liensCite, liensCitePar}: the CITATION links of the article, outgoing (sens
     * source) and incoming (sens cible), in DILA's document order. PISTE's own order is internal
     * (indexing batches) and is not reproduced; compare.py matches these lists by id.
     */
    public ObjectNode related(String articleId) {
        ObjectNode out = Piste.object();
        out.put("executionTime", 0);
        ArrayNode cite = out.putArray("liensCite");
        ArrayNode citePar = out.putArray("liensCitePar");
        Optional<Map<String, Object>> article = article(articleId);
        List<Map<String, Object>> rows = article.map(a -> liens(a, "CITATION")).orElse(List.of());
        LocalDate sourceDebut = article.map(a -> ArticleView.date(a.get("date_debut"))).orElse(null);
        Set<String> versionIds = new LinkedHashSet<>();
        Set<String> articleIds = new LinkedHashSet<>();
        Set<String> cids = new LinkedHashSet<>();
        for (Map<String, Object> r : rows) {
            String id = (String) r.get("id");
            if (id != null && id.startsWith("LEGITEXT")) {
                versionIds.add(id);
            } else if (id != null && id.startsWith("JORFTEXT")) {
                cids.add(id);
            } else if (id != null && id.startsWith("LEGIARTI")) {
                articleIds.add(id);
            }
        }
        Map<String, Map<String, Object>> versions = versionIds.isEmpty() ? Map.of() : data.texteVersions(versionIds);
        Map<String, Map<String, Object>> chronicles = cids.isEmpty() ? Map.of() : data.texteByCid(cids);
        Map<String, Map<String, Object>> articles = articleIds.isEmpty() ? Map.of() : data.articlesById(articleIds);
        for (Map<String, Object> r : rows) {
            ArrayNode target = "source".equals(r.get("sens")) ? cite : citePar;
            ObjectNode n = target.addObject();
            n.put("name", (String) r.get("libelle"));
            String id = (String) r.get("id");
            n.put("id", id);
            n.putNull("cidParent");
            n.put("cidText", (String) r.get("cidtexte"));
            LocalDate vigeur = vigeur(id, sourceDebut, versions, articles, chronicles);
            if (vigeur == null) {
                n.putNull("dateVigeur");
            } else {
                n.put("dateVigeur", Piste.ms(vigeur));
            }
            n.put("nature", nature(r));
        }
        return out;
    }

    /**
     * {executionTime, oldTexts, newTexts}: the CONCORDANCE links — the older texts this article
     * corresponds to (sens source), and the newer ones pointing back (sens cible).
     */
    public ObjectNode concordance(String articleId) {
        ObjectNode out = Piste.object();
        out.put("executionTime", 0);
        ArrayNode oldTexts = out.putArray("oldTexts");
        ArrayNode newTexts = out.putArray("newTexts");
        for (Map<String, Object> r : article(articleId).map(a -> liens(a, null)).orElse(List.of())) {
            if (!ArticleView.CONCORDANCES.contains((String) r.get("typelien"))) {
                continue;
            }
            ObjectNode n = ("source".equals(r.get("sens")) ? oldTexts : newTexts).addObject();
            n.put("name", (String) r.get("libelle"));
            n.put("id", (String) r.get("id"));
            n.putNull("cid");
            n.put("idText", (String) r.get("cidtexte"));
            n.put("nature", nature(r));
            n.putNull("dateDebut");
            n.putNull("dateFin");
            n.putArray("modifications");
        }
        return out;
    }

    /**
     * {executionTime, oldTexts, newTexts}: articles numbered like {@code articleNum} in former or
     * later texts. The LEGI dataset gave no positive case — PISTE answered empty for a code article
     * (Code rural L641-7) and for a loi article (78-17 art. 1) alike (probed 2026-12-19) — so the
     * empty shape is what we can reproduce; the selection rule stays to be measured on a positive
     * case (likely tied to recodifications, i.e. data the LEGI dump does not carry).
     */
    public ObjectNode sameNum(String textCid, String articleCid, String articleNum, String date) {
        ObjectNode out = Piste.object();
        out.put("executionTime", 0);
        out.putArray("oldTexts");
        out.putArray("newTexts");
        return out;
    }

    private Optional<Map<String, Object>> article(String articleId) {
        return articleId == null ? Optional.empty() : data.article(articleId);
    }

    /** The article's LIEN rows filtered by type (null: every row), in document order. */
    private List<Map<String, Object>> liens(Map<String, Object> article, String type) {
        String id = (String) article.get("id");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : data.liens(id, (String) article.get("fond"), (String) article.get("texte_dir"))) {
            if (type == null || type.equals(r.get("typelien"))) {
                out.add(r);
            }
        }
        return out;
    }

    /**
     * Start of force of the linked document: a LEGITEXT version starts on its date_debut, a whole
     * JORFTEXT chronicle starts at its Journal officiel publication. An article target that was
     * already in force when the citing version started keeps its own date_debut; one that began
     * later (a citation attached after the fact) gets the open end, 2999.
     */
    private static LocalDate vigeur(String id, LocalDate sourceDebut, Map<String, Map<String, Object>> versions,
            Map<String, Map<String, Object>> articles, Map<String, Map<String, Object>> chronicles) {
        if (id == null) {
            return null;
        }
        if (id.startsWith("LEGITEXT")) {
            Map<String, Object> t = versions.get(id);
            return t == null ? null : ArticleView.date(t.get("date_debut"));
        }
        if (id.startsWith("LEGIARTI")) {
            Map<String, Object> a = articles.get(id);
            LocalDate debut = a == null ? null : ArticleView.date(a.get("date_debut"));
            return debut != null && sourceDebut != null && !debut.isAfter(sourceDebut) ? debut : Piste.END;
        }
        if (id.startsWith("JORFTEXT")) {
            Map<String, Object> t = chronicles.get(id);
            return t == null ? null : Publication.date(t);
        }
        return null;
    }

    /** PISTE's two natures here: CODE for code texts, LODA for everything else (loi, décret, arrêté…). */
    private static String nature(Map<String, Object> r) {
        return "CODE".equals(r.get("naturetexte")) ? "CODE" : "LODA";
    }
}
