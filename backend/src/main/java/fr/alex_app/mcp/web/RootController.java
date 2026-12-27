package fr.alex_app.mcp.web;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Service banner: the entry points of this deployment (health, docs, the two served contracts). */
@RestController
class RootController {

    private final String version;

    RootController(@Value("${alex.alex_mcp.version:dev}") String version) {
        this.version = version;
    }

    @GetMapping("/")
    Map<String, String> root() {
        return Map.of(
                "service", "mcp-api",
                "version", version,
                "health", "/healthz/readiness",
                "docs", "/swagger-ui.html",
                "mcp", "/mcp",
                "stats", "/stats",
                "legifrance-spec", "/legifrance-v2.json",
                "judilibre-spec", "/judilibre.json");
    }
}
