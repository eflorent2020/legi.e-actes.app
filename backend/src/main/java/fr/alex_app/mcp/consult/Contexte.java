package fr.alex_app.mcp.consult;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The CONTEXTE/TEXTE view that both article and section answers carry ({@code context}: titresTM +
 * titreTxt), built from the contexte jsonb the importer stores. The live API differs between the two:
 * the xPath prefix follows the document (ARTICLE / SECTION_TA), and in a section context PISTE leaves
 * every etat and the titreTxt cid empty.
 */
@Component
public class Contexte {

    public static final String ARTICLE = "/ARTICLE/CONTEXTE/TEXTE";
    static final String SECTION = "/SECTION_TA/CONTEXTE/TEXTE";

    private final LegiData data;

    Contexte(LegiData data) {
        this.data = data;
    }

    /** One TITRE_TM per level of CONTEXTE/TEXTE/TM: the title valid at {@code at}, else the last one. */
    public List<ObjectNode> titresTM(JsonNode ctx, LocalDate at, String prefix, boolean sectionMode) {
        List<ObjectNode> out = new ArrayList<>();
        List<JsonNode> chosen = new ArrayList<>();
        for (JsonNode level : ctx.path("tm")) {
            JsonNode pick = null;
            for (JsonNode t : level) {
                if (at != null && contains(t, at)) {
                    pick = t;
                }
            }
            chosen.add(pick != null ? pick : level.get(level.size() - 1));
        }
        Set<String> ids = new LinkedHashSet<>();
        if (!sectionMode) {
            chosen.forEach(t -> ids.add(t.path("id").asString("")));
        }
        Map<String, Map<String, Object>> links = ids.isEmpty() ? Map.of() : data.sectionLinks(ids);
        StringBuilder xpath = new StringBuilder(prefix);
        for (JsonNode t : chosen) {
            xpath.append("/TM");
            String sid = t.path("id").asString(null);
            Map<String, Object> link = links.get(sid);
            ObjectNode n = Piste.object();
            n.put("debut", t.path("debut").asString(null));
            n.put("fin", t.path("fin").asString(null));
            n.put("titre", t.path("titre").asString(null));
            n.put("xPath", xpath + "/TITRE_TM");
            n.put("cid", sectionMode || link == null || link.get("cid") == null ? sid : (String) link.get("cid"));
            n.put("id", sid);
            n.put("etat", sectionMode ? "" : link != null ? (String) link.get("etat") : null);
            out.add(n);
        }
        return out;
    }

    /** The full context node: titresTM, nombreVersionParent, longeurChemin, titreTxt. */
    ObjectNode context(JsonNode ctx, List<ObjectNode> tms, JsonNode struct, String prefix, boolean sectionMode) {
        ObjectNode c = Piste.object();
        ArrayNode tm = c.putArray("titresTM");
        tms.forEach(tm::add);
        c.put("nombreVersionParent", tms.isEmpty() ? 0 : 1);
        c.put("longeurChemin", tms.isEmpty() ? 0 : tms.getLast().path("xPath").asString("").length());
        ArrayNode txt = c.putArray("titreTxt");
        for (JsonNode t : ctx.path("titres")) {
            ObjectNode n = txt.addObject();
            n.put("debut", t.path("debut").asString(null));
            n.put("fin", t.path("fin").asString(null));
            n.put("titre", t.path("titre").asString(null));
            n.put("xPath", prefix + "/TITRE_TXT");
            n.put("cid", sectionMode ? "" : ctx.path("cid").asString(null));
            String idTxt = t.path("id_txt").asString(null);
            n.put("id", idTxt);
            n.put("etat", sectionMode ? "" : versionEtat(struct, idTxt));
        }
        return c;
    }

    private static String versionEtat(JsonNode struct, String id) {
        if (struct == null) {
            return "";
        }
        for (JsonNode v : struct) {
            if (v.path("id").asString("").equals(id)) {
                return v.path("etat").asString("");
            }
        }
        return "";
    }

    private static boolean contains(JsonNode t, LocalDate at) {
        Long d = Piste.ms(t.path("debut").asString(null));
        Long f = Piste.ms(t.path("fin").asString(null));
        long x = Piste.ms(at);
        return d != null && f != null && d <= x && x < f;
    }
}
