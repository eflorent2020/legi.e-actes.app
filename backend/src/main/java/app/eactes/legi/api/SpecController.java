package app.eactes.legi.api;

import java.io.IOException;
import java.io.InputStream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The vendored Légifrance contract (openapi/legifrance-v2.json), served for Swagger UI and clients with this
 * deployment's host, root base path and no OAuth (the API is open; PISTE Bearer tokens are ignored).
 */
@RestController
class SpecController {

    private final byte[] spec;

    SpecController(ObjectMapper mapper, @Value("${legi.public-host:api.legi.e-actes.app}") String host)
            throws IOException {
        ObjectNode root;
        try (InputStream in = new ClassPathResource("openapi/legifrance-v2.json").getInputStream()) {
            root = (ObjectNode) mapper.readTree(in);
        }
        root.put("host", host);
        root.put("basePath", "/");
        root.remove("securityDefinitions");
        root.remove("security");
        for (JsonNode path : root.path("paths")) {
            for (JsonNode op : path) {
                if (op instanceof ObjectNode o) {
                    o.remove("security");
                }
            }
        }
        ObjectNode info = (ObjectNode) root.path("info");
        info.put("description", "Légifrance-compatible API served by legi.e-actes.app from the DILA open data. "
                + "Every operation lives under the /legifrance prefix (POST /legifrance/consult/getArticle…); "
                + "implemented operations answer like the live PISTE API, the others 501 Not Implemented until "
                + "implemented. " + info.path("description").asString(""));
        this.spec = mapper.writeValueAsBytes(root);
    }

    @GetMapping(path = "/legifrance-v2.json", produces = MediaType.APPLICATION_JSON_VALUE)
    byte[] spec() {
        return spec;
    }
}
