package fr.alex_app.mcp.consult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** consult/getArticle, getArticleWithIdAndNum, getArticleByCid. */
@Service
public class ArticleService {

    private final LegiData data;
    private final ArticleView view;
    private final ObjectMapper json;

    ArticleService(LegiData data, ArticleView view, ObjectMapper json) {
        this.data = data;
        this.view = view;
        this.json = json;
    }

    /** {executionTime, dereferenced, article}; article null when unknown (as PISTE). */
    public ObjectNode getArticle(String id) {
        return wrap(id == null ? Optional.empty() : data.article(id));
    }

    public ObjectNode getArticleWithIdAndNum(String textId, String num) {
        if (textId == null || num == null) {
            return wrap(Optional.empty());
        }
        return wrap(data.texteCid(textId).flatMap(cid -> data.articleByNum(cid, num)));
    }

    /** Every version of the article whose chronical id (first version) is cid, newest first. */
    public ObjectNode getArticleByCid(String cid) {
        ObjectNode out = Piste.object();
        out.put("executionTime", 0);
        ArrayNode list = out.putArray("listArticle");
        Optional<Map<String, Object>> any = cid == null ? Optional.empty() : data.article(cid);
        if (any.isEmpty()) {
            return out;
        }
        List<String> ids = new ArrayList<>();
        for (JsonNode v : json.readTree(String.valueOf(any.get().get("versions")))) {
            ids.add(v.path("id").asString(""));
        }
        List<Map<String, Object>> rows = new ArrayList<>(data.articles(ids));
        rows.sort(Comparator.<Map<String, Object>, java.time.LocalDate>comparing(
                        r -> ArticleView.date(r.get("date_debut")), Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(r -> ArticleView.date(r.get("date_fin")), Comparator.nullsLast(Comparator.naturalOrder())));
        rows.forEach(r -> list.add(view.article(r)));
        return out;
    }

    private ObjectNode wrap(Optional<Map<String, Object>> row) {
        ObjectNode out = Piste.envelope();
        out.set("article", row.map(view::article).map(JsonNode.class::cast).orElse(Piste.JSON.nullNode()));
        return out;
    }
}
