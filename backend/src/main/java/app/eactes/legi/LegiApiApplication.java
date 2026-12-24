package app.eactes.legi;

import java.util.Set;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * One image, two roles. Without arguments: the HTTP API. With a command (see {@link app.eactes.legi.importer.ImportCommand}):
 * a one-shot importer without web server, e.g. {@code docker compose run --rm importer sync}.
 */
@SpringBootApplication
public class LegiApiApplication {

    static final Set<String> COMMANDS = Set.of("sync", "import", "reimport", "reindex", "search-sync",
            "judilibre-full", "judilibre-check");

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(LegiApiApplication.class);
        if (args.length > 0 && COMMANDS.contains(args[0])) {
            app.setWebApplicationType(WebApplicationType.NONE);
            app.setAdditionalProfiles("importer");
            System.exit(SpringApplication.exit(app.run(args)));
        }
        app.run(args);
    }
}
