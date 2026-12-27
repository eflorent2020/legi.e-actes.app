package fr.alex_app.mcp.stats;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

import fr.alex_app.mcp.judilibre.JudilibreStore;
import fr.alex_app.mcp.judilibre.local.JudilibreModeConfig;

/** Câblage de {@code GET /stats} (API seule, pas l'importeur) : le mode Judilibre vient du routage existant. */
@Configuration
@Profile("!importer")
class StatsConfig {

    @Bean
    JudilibreStats judilibreStats(JdbcTemplate jdbc, JudilibreStore store, JudilibreModeConfig.Routing routing,
            @Value("${alex.alex_mcp.judilibre.check.count-to-be-deleted:true}") boolean countToBeDeleted) {
        return new JudilibreStats(jdbc, store, routing.backend(), countToBeDeleted);
    }

    @Bean
    StatsService statsService(JdbcTemplate jdbc, JudilibreStats judilibreStats) {
        return new StatsService(jdbc, judilibreStats, Clock.systemUTC());
    }
}
