package fr.alex_app.mcp.judilibre;

import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Les réglages et le stockage de la copie JUDILIBRE, partagés par l'API (statut) et l'importeur. */
@Configuration
public class JudilibreConfig {

    @Bean
    JudilibreSettings judilibreSettings(
            @Value("${alex.alex_mcp.judilibre.import.rps:4}") double rps,
            @Value("${alex.alex_mcp.judilibre.import.concurrency:2}") int concurrency,
            @Value("${alex.alex_mcp.judilibre.import.daily-calls:50000}") long dailyCalls,
            @Value("${alex.alex_mcp.judilibre.import.daily-bytes:50000000000}") long dailyBytes,
            @Value("${alex.alex_mcp.judilibre.import.delta-daily-calls:10000}") long deltaDailyCalls,
            @Value("${alex.alex_mcp.judilibre.import.reserve:200000}") long reserve,
            @Value("${alex.alex_mcp.judilibre.import.dir:./data/judilibre}") String dir,
            @Value("${alex.alex_mcp.judilibre.index:false}") boolean index,
            @Value("${alex.alex_mcp.judilibre.check.count-to-be-deleted:true}") boolean countToBeDeleted) {
        return new JudilibreSettings(rps, concurrency, dailyCalls, dailyBytes, deltaDailyCalls, reserve,
                Path.of(dir), index, countToBeDeleted);
    }

    @Bean
    JudilibreStore judilibreStore(JdbcTemplate jdbc, PlatformTransactionManager tm, JudilibreSettings settings) {
        return new JudilibreStore(jdbc, new TransactionTemplate(tm), settings.index());
    }
}
