package app.eactes.legi.web;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Service banner. The Legifrance-compatible endpoints come in later steps. */
@RestController
class RootController {

    private final String version;

    RootController(@Value("${legi.version:dev}") String version) {
        this.version = version;
    }

    @GetMapping("/")
    Map<String, String> root() {
        return Map.of(
                "service", "legi-api",
                "version", version,
                "health", "/healthz/readiness",
                "docs", "/swagger-ui.html",
                "spec", "/legifrance-v2.json");
    }
}
