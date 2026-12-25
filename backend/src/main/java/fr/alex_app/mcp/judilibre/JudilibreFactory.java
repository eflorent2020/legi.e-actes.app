package fr.alex_app.mcp.judilibre;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import fr.alex_app.mcp.piste.PisteAuth;
import tools.jackson.databind.ObjectMapper;

/** Construit les objets de l'importeur JUDILIBRE (profil importer) à partir de la configuration. */
@Component
@Profile("importer")
public class JudilibreFactory {

    private final ObjectMapper mapper;
    private final JudilibreStore store;
    private final JudilibreSettings settings;
    private final String url;
    private final String oauthUrl;
    private final String clientId;
    private final String clientSecret;

    JudilibreFactory(ObjectMapper mapper, JudilibreStore store, JudilibreSettings settings,
            @Value("${alex.alex_mcp.judilibre.url:https://api.piste.gouv.fr/cassation/judilibre/v1.0}") String url,
            @Value("${alex.alex_mcp.piste.oauth-url:https://oauth.piste.gouv.fr/api/oauth/token}") String oauthUrl,
            @Value("${alex.alex_mcp.judilibre.client-id:}") String clientId,
            @Value("${alex.alex_mcp.judilibre.client-secret:}") String clientSecret) {
        this.mapper = mapper;
        this.store = store;
        this.settings = settings;
        this.url = url;
        this.oauthUrl = oauthUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    /** Vrai si les identifiants PISTE sont présents (sinon JUDILIBRE est ignoré par sync). */
    public boolean configured() {
        return !clientId.isBlank() && !clientSecret.isBlank();
    }

    public JudilibreSettings settings() {
        return settings;
    }

    public JudilibreSync sync(BooleanSupplier yieldRequested) {
        return create(store, settings, mapper, url, oauthUrl, clientId, clientSecret, Clock.systemUTC(),
                d -> Thread.sleep(d), yieldRequested);
    }

    /** L'assemblage, réutilisé par les tests (horloge et attente injectées). */
    public static JudilibreSync create(JudilibreStore store, JudilibreSettings settings, ObjectMapper mapper,
            String url, String oauthUrl, String clientId, String clientSecret, Clock clock,
            JudilibreRateLimiter.Sleeper sleeper, BooleanSupplier yieldRequested) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        PisteAuth auth = new PisteAuth(oauthUrl, clientId, clientSecret, http, mapper);
        JudilibreRateLimiter limiter = new JudilibreRateLimiter(clock, sleeper, settings);
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        for (Scope s : Scope.values()) {
            long[] u = store.usage(s, today);
            limiter.restore(s, today, u[0], u[1]);
        }
        JudilibreClient client = new JudilibreClient(url, auth, http, mapper, limiter, store::recordUsage, clock,
                sleeper, () -> ThreadLocalRandom.current().nextDouble());
        return new JudilibreSync(client, store, new NdjsonArchive(settings.archiveDir(), mapper), settings, clock,
                yieldRequested);
    }
}
