package fr.alex_app.mcp.consult;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** consult/getSectionByCid: "la liste des sections par leur identifiant commun". */
@Service
public class SectionService {

    private final LegiData data;
    private final SectionView view;

    SectionService(LegiData data, SectionView view) {
        this.data = data;
        this.view = view;
    }

    /**
     * {executionTime, listSection}: one entry per TA version of the section chronicle, oldest start
     * first (the recorded reference has a single version; the multi-version order is a convention).
     */
    public ObjectNode getSectionByCid(String cid) {
        ObjectNode out = Piste.object();
        out.put("executionTime", 0);
        ArrayNode list = out.putArray("listSection");
        if (cid == null) {
            return out;
        }
        List<String> ids = new ArrayList<>(data.sectionVersionIds(cid));
        if (ids.isEmpty()) {
            ids.add(cid);   // a TA that no structure link references (e.g. an orphan copy)
        }
        Map<String, Map<String, Object>> tas = data.sectionTas(ids);
        Map<String, Map<String, Object>> links = data.sectionLinks(tas.keySet());
        List<String> ordered = new ArrayList<>(tas.keySet());
        ordered.sort(Comparator.comparing((String id) -> {
            Map<String, Object> link = links.get(id);
            return link == null ? null : ArticleView.date(link.get("debut"));
        }, Comparator.nullsLast(Comparator.comparing(LocalDate::toEpochDay))));
        for (String id : ordered) {
            list.add(view.section(tas.get(id), links.get(id), cid));
        }
        return out;
    }
}
