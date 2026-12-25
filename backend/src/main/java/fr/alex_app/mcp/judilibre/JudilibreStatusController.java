package fr.alex_app.mcp.judilibre;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import tools.jackson.databind.ObjectMapper;

/**
 * GET /judilibre-copie/status : l'état de la copie JUDILIBRE, hors contrat JUDILIBRE (docs/JUDILIBRE-importer.md
 * §11). Protégée par le filtre d'authentification e-actes (alex.alex_mcp.auth.protect). Le même état nourrit
 * l'indicateur de santé {@code judilibreCopie} : WARNING (HTTP 200) quand une alerte est levée — une copie en
 * retard ne doit pas faire redémarrer l'API ni la déclarer indisponible.
 */
@RestController
@Profile("!importer")
public class JudilibreStatusController {

    /** Statut de santé « copie à surveiller » : ni UP ni DOWN, servi en 200 (application.yml). */
    public static final Status WARNING = new Status("WARNING");

    private final JudilibreStatus status;

    JudilibreStatusController(JudilibreStatus status) {
        this.status = status;
    }

    @GetMapping("/judilibre-copie/status")
    ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(status.status());
    }

    @Configuration
    @Profile("!importer")
    static class Beans {

        @Bean
        JudilibreStatus judilibreStatus(JdbcTemplate jdbc, JudilibreStore store, ObjectMapper mapper,
                ElasticsearchClient es, @Value("${alex.alex_mcp.search.prefix:legi}") String prefix,
                fr.alex_app.mcp.judilibre.local.JudilibreModeConfig.Routing routing) {
            String alias = prefix + "_judilibre";
            String backend = routing.backend().header();
            return new JudilibreStatus(jdbc, store, mapper, Clock.systemUTC(), backend, () -> {
                try {
                    if (!es.indices().existsAlias(a -> a.name(alias)).value()) {
                        return null;
                    }
                    return es.count(c -> c.index(alias)).count();
                } catch (Exception e) {
                    return null;
                }
            }, () -> fr.alex_app.mcp.judilibre.local.ShadowReport.of(jdbc, backend));
        }

        @Bean("judilibreCopie")
        HealthIndicator judilibreCopie(JudilibreStatus status) {
            return () -> {
                try {
                    Map<String, Object> s = status.status();
                    return Boolean.TRUE.equals(s.get("ok")) ? Health.up().build()
                            : Health.status(WARNING).withDetail("alertes", s.getOrDefault("alertes", List.of()))
                                    .build();
                } catch (RuntimeException e) {
                    return Health.unknown().withDetail("erreur", e.getClass().getSimpleName()).build();
                }
            };
        }
    }
}
