package fr.alex_app.mcp.api;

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
 * The two vendored contracts (openapi/legifrance-v2.json, openapi/judilibre.json), served for Swagger UI and
 * clients, rewritten for this deployment: its host and no security (the APIs are open; PISTE Bearer tokens and
 * JUDILIBRE KeyId headers are ignored). The mount prefixes (/legifrance, /judilibre) are baked into the
 * vendored paths themselves.
 */
@RestController
class SpecController {

    private final byte[] legifrance;
    private final byte[] judilibre;

    SpecController(ObjectMapper mapper, @Value("${alex.alex_mcp.public-host:api.legi.e-actes.app}") String host)
            throws IOException {
        this.legifrance = legifrance(mapper, host);
        this.judilibre = judilibre(mapper);
    }

    /** The Légifrance swagger: every vendored path carries the /legifrance prefix, basePath rewritten to /. */
    private static byte[] legifrance(ObjectMapper mapper, String host) throws IOException {
        ObjectNode root = read(mapper, "openapi/legifrance-v2.json");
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
        info.put("description", "Légifrance-compatible API served by mcp.e-actes.app from the DILA open data. "
                + "Every operation lives under the /legifrance prefix (POST /legifrance/consult/getArticle…); "
                + "implemented operations answer like the live PISTE API, the others 501 Not Implemented until "
                + "implemented. " + info.path("description").asString(""));
        return mapper.writeValueAsBytes(root);
    }

    /**
     * The JUDILIBRE contract: the vendored paths carry the /judilibre prefix; the served copy groups the
     * operations under a single judilibre tag (the upstream contract has none).
     */
    private static byte[] judilibre(ObjectMapper mapper) throws IOException {
        ObjectNode root = read(mapper, "openapi/judilibre.json");
        if (root.path("components") instanceof ObjectNode components) {
            components.remove("securitySchemes");
        }
        root.putArray("tags").addObject()
                .put("name", "judilibre")
                .put("description", "The JUDILIBRE operations of the Cour de cassation contract, under /judilibre.");
        for (JsonNode path : root.path("paths")) {
            for (JsonNode op : path) {
                if (op instanceof ObjectNode o) {
                    o.remove("security");
                    o.putArray("tags").add("judilibre");
                }
            }
        }
        ObjectNode info = (ObjectNode) root.path("info");
        info.put("description", "JUDILIBRE-compatible API served by mcp.e-actes.app: a mirror of the Cour de "
                + "cassation contract, endpoints under /judilibre, proxied to the live JUDILIBRE API on PISTE "
                + "(no authentication on our side). " + info.path("description").asString(""));
        return mapper.writeValueAsBytes(root);
    }

    private static ObjectNode read(ObjectMapper mapper, String resource) throws IOException {
        try (InputStream in = new ClassPathResource(resource).getInputStream()) {
            return (ObjectNode) mapper.readTree(in);
        }
    }

    @GetMapping(path = "/legifrance-v2.json", produces = MediaType.APPLICATION_JSON_VALUE)
    byte[] legifrance() {
        return legifrance;
    }

    @GetMapping(path = "/judilibre.json", produces = MediaType.APPLICATION_JSON_VALUE)
    byte[] judilibre() {
        return judilibre;
    }
}
