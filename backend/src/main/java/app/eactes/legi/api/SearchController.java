package app.eactes.legi.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import app.eactes.legi.generated.api.SearchControllerApi;
import app.eactes.legi.generated.model.SearchRequestDTO;
import app.eactes.legi.generated.model.SearchResponseDTO;
import app.eactes.legi.search.SearchService;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Légifrance "Search Controller" (tag of the vendored swagger). Every operation not overridden here answers
 * 501 Not Implemented through the generated default methods; implementations land operation by operation.
 */
@RestController
public class SearchController implements SearchControllerApi {

    private final SearchService search;
    private final ObjectMapper json;

    public SearchController(SearchService search, ObjectMapper json) {
        this.search = search;
        this.json = json;
    }

    @Override
    public ResponseEntity<SearchResponseDTO> searchUsingPOST(SearchRequestDTO r) {
        ObjectNode req = r == null ? json.createObjectNode() : json.valueToTree(r);
        return app.eactes.legi.consult.Responses.ok(search.search(req));
    }
}
