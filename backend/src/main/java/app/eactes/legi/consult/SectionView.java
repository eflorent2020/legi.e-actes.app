package app.eactes.legi.consult;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A section (TA document) as the live API answers it in consult/getSectionByCid (rules measured on
 * backend/src/test/resources/piste/getSectionByCid.json): the id carries the ".xml" of the TA file,
 * the article links keep DILA's archive path with a leading slash, and the context follows the
 * SECTION_TA variant (see {@link Contexte}).
 */
@Component
class SectionView {

    private final LegiData data;
    private final Contexte contexte;
    private final ObjectMapper json;

    SectionView(LegiData data, Contexte contexte, ObjectMapper json) {
        this.data = data;
        this.contexte = contexte;
        this.json = json;
    }

    /** One listSection entry: the TA document {@code ta}, its structure link {@code link} (nullable). */
    ObjectNode section(Map<String, Object> ta, Map<String, Object> link, String cid) {
        String id = (String) ta.get("id");
        JsonNode ctx = json.readTree(String.valueOf(ta.get("contexte")));
        LocalDate debut = link == null ? null : ArticleView.date(link.get("debut"));
        List<ObjectNode> tms = contexte.titresTM(ctx, debut, Contexte.SECTION, true);
        List<Map<String, Object>> children = data.structureChildren(id);
        List<String> articleIds = new ArrayList<>();
        List<String> sectionIds = new ArrayList<>();
        for (Map<String, Object> c : children) {
            if ("A".equals(String.valueOf(c.get("kind")).trim())) {
                articleIds.add((String) c.get("id"));
            } else {
                sectionIds.add((String) c.get("id"));
            }
        }
        Map<String, Map<String, Object>> articles = articleIds.isEmpty() ? Map.of() : data.articlesById(articleIds);
        Map<String, Map<String, Object>> childTas = sectionIds.isEmpty() ? Map.of() : data.sectionTas(sectionIds);

        ObjectNode o = Piste.object();
        ArrayNode la = o.putArray("liensArticle");
        ArrayNode ls = o.putArray("liensSection");
        for (Map<String, Object> c : children) {
            boolean article = "A".equals(String.valueOf(c.get("kind")).trim());
            ObjectNode n = (article ? la : ls).addObject();
            String childId = (String) c.get("id");
            n.put("id", childId);
            if (article) {
                Map<String, Object> a = articles.get(childId);
                n.put("url", archiveUrl(a == null ? null : a.get("url")));
            } else {
                n.put("cid", (String) c.get("cid"));
                n.put("titre", (String) c.get("titre"));
                Map<String, Object> childTa = childTas.get(childId);
                n.put("commentaire", childTa == null ? null : (String) childTa.get("commentaire"));
                n.putNull("renvoi");
                n.putNull("renvoiNum");
                // the TA file path is not stored; PISTE's url for a section link stays unreproduced
                n.putNull("url");
            }
            putMs(n, "dateDebut", ArticleView.date(c.get("debut")));
            putMs(n, "dateFin", ArticleView.date(c.get("fin")));
            n.put("etat", (String) c.get("etat"));
            if (!article) {
                n.putNull("ordre");
            }
        }
        // TA documents carry no LIENS in the LEGI archives (checked on the dev import: 0 rows)
        o.putArray("liensModification");
        o.put("id", id + ".xml");
        o.put("titre", (String) ta.get("titre_ta"));
        o.put("commentaire", (String) ta.get("commentaire"));
        putMs(o, "dateDebut", debut);
        putMs(o, "dateFin", link == null ? null : ArticleView.date(link.get("fin")));
        o.put("cid", link != null && link.get("cid") != null ? (String) link.get("cid") : cid);
        o.putNull("refInjection");
        o.put("idTechInjection", "index_DATA_NEXT_SECTION_" + id);
        o.putNull("nota");
        o.putNull("notaHtml");
        o.set("context", contexte.context(ctx, tms, null, Contexte.SECTION, true));
        return o;
    }

    /** 'article/LEGI/ARTI/…/ID.xml' (archive-relative, as imported) -> '/LEGI/ARTI/…/ID.xml' (as PISTE serves). */
    static String archiveUrl(Object url) {
        if (url == null) {
            return null;
        }
        String s = url.toString();
        int slash = s.indexOf('/');
        return slash < 0 ? s : s.substring(slash);
    }

    private static void putMs(ObjectNode n, String field, LocalDate d) {
        Optional.ofNullable(d).ifPresentOrElse(x -> n.put(field, Piste.ms(x)), () -> n.putNull(field));
    }
}
