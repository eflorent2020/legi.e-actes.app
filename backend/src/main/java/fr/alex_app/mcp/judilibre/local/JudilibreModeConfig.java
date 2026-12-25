package fr.alex_app.mcp.judilibre.local;

import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

import fr.alex_app.mcp.mcp.JudilibreUpstream;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import tools.jackson.databind.ObjectMapper;

/**
 * The service mode of the API (not of the importer): ALEX_MCP_JUDILIBRE_BACKEND, the local copy, the shadow
 * comparison and the router the MCP tools and the REST proxy use (docs/JUDILIBRE-importer.md §11).
 */
@Configuration
@Profile("!importer")
public class JudilibreModeConfig {

    private static final Logger log = LoggerFactory.getLogger(JudilibreModeConfig.class);

    /** Everything a request needs to be routed: the mode, the copy, its freshness, the comparator (shadow only). */
    public record Routing(JudilibreBackend backend, LocalJudilibreSource local, ShadowComparator shadow,
            CopyFreshness freshness) {
    }

    @Bean
    LocalJudilibreSource localJudilibreSource(ElasticsearchClient es, JdbcTemplate jdbc, ObjectMapper json,
            @Value("${alex.alex_mcp.search.prefix:legi}") String prefix) {
        return new LocalJudilibreSource(es, jdbc, json, prefix, Clock.systemUTC());
    }

    @Bean(destroyMethod = "")
    Routing judilibreRouting(LocalJudilibreSource local, JdbcTemplate jdbc, ObjectMapper json,
            @Value("${alex.alex_mcp.judilibre.backend:live}") String backend, @Value("${alex.alex_mcp.judilibre.index:false}") boolean index,
            @Value("${alex.alex_mcp.judilibre.max-staleness:48h}") Duration maxStaleness,
            @Value("${alex.alex_mcp.judilibre.shadow.threads:2}") int threads, @Value("${alex.alex_mcp.judilibre.shadow.queue:1000}") int queue) {
        JudilibreBackend mode = JudilibreBackend.parse(backend, index);
        CopyFreshness freshness = new CopyFreshness(jdbc, maxStaleness, Clock.systemUTC());
        ShadowComparator shadow = mode == JudilibreBackend.SHADOW
                ? new ShadowComparator(local, freshness, jdbc, json, Clock.systemUTC(), threads, queue)
                : null;
        log.info("JUDILIBRE: backend {} (max staleness {}{})", mode.header(), maxStaleness,
                shadow == null ? "" : ", shadow " + threads + " threads, queue " + queue);
        return new Routing(mode, local, shadow, freshness);
    }

    /** Writes the last shadow minute at shutdown. */
    @Bean(destroyMethod = "close")
    AutoCloseable judilibreShadowShutdown(Routing routing) {
        return () -> {
            if (routing.shadow() != null) {
                routing.shadow().close();
            }
        };
    }

    @Bean
    @Primary
    JudilibreRouter judilibreRouter(Routing r, JudilibreUpstream live) {
        return new JudilibreRouter(r.backend(), live, r.local(), r.shadow(), r.freshness());
    }
}
