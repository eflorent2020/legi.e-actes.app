package fr.alex_app.mcp.stats;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import fr.alex_app.mcp.web.CorsConfig;

/**
 * {@code GET /stats} est public, cache 24 h, ETag/304 (docs/STATS.md §4, §7). Le service est simulé : on
 * vérifie le contrat HTTP (en-têtes, conditionnel, CORS), pas les compteurs (StatsServiceTest).
 */
@WebMvcTest(StatsController.class)
@Import(CorsConfig.class)
class StatsControllerTest {

    private static final String ETAG = "\"abc123\"";
    private static final Instant MODIFIED = Instant.parse("2026-12-26T22:49:50Z");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("alex.alex_mcp.cors-origins", () -> "https://mcp.alex-app.fr");
        registry.add("alex.alex_mcp.stats.max-age", () -> "24h");
    }

    @Autowired
    MockMvc mvc;

    @MockitoBean
    StatsService service;

    @BeforeEach
    void stub() {
        Map<String, Object> body = Map.of("genere_le", MODIFIED, "legifrance", Map.of("articles", 3));
        when(service.current()).thenReturn(new StatsService.Result(body, ETAG, MODIFIED));
    }

    @Test
    void publicAndCached24h() throws Exception {
        mvc.perform(get("/stats"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=86400")))
                .andExpect(header().string("Cache-Control", containsString("public")))
                .andExpect(header().string("ETag", ETAG))
                .andExpect(jsonPath("$.genere_le").exists());
    }

    @Test
    void matchingIfNoneMatchAnswers304() throws Exception {
        mvc.perform(get("/stats").header("If-None-Match", ETAG))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", ETAG));
    }

    @Test
    void weakValidatorAndJokerMatch() throws Exception {
        mvc.perform(get("/stats").header("If-None-Match", "W/" + ETAG))
                .andExpect(status().isNotModified());
        mvc.perform(get("/stats").header("If-None-Match", "*"))
                .andExpect(status().isNotModified());
    }

    @Test
    void differentEtagAnswers200() throws Exception {
        mvc.perform(get("/stats").header("If-None-Match", "\"other\""))
                .andExpect(status().isOk());
    }

    @Test
    void corsPreflightPasses() throws Exception {
        mvc.perform(options("/stats").header("Origin", "https://mcp.alex-app.fr")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://mcp.alex-app.fr"));
    }
}
