package app.eactes.legi.auth;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Le branchement de l'autorisation des services e-actes (e-actes.app/DESIGN.md §2) : les clés de l'émetteur, la
 * vérification jeton + preuve DPoP, et le filtre posé sur les routes qui l'exigent — le serveur MCP ici
 * ({@code legi.auth.protect}, {@code /mcp} par défaut).
 *
 * Tout vient de la configuration ({@code legi.auth.*}, variables {@code LEGI_AUTH_*}) ; les valeurs par défaut
 * d'application.yml sont celles de la production : émetteur {@code https://api.e-actes.app}, ressource
 * {@code https://mcp.e-actes.app} (l'audience du jeton), scope {@code mcp:tools}, client
 * {@code eactes-desktop}, rôles {@code CUSTOMER} et {@code FREEBIE}.
 */
@Configuration
class McpAuthConfig {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    @Bean
    DpopAuthorizer eactesAuthorizer(
            @Value("${legi.auth.jwks-url}") String jwksUrl,
            @Value("${legi.auth.issuer}") String issuer,
            @Value("${legi.auth.resource}") String resource,
            @Value("${legi.auth.client-id}") String clientId,
            @Value("${legi.auth.scope}") String scope,
            @Value("${legi.auth.roles}") String[] roles) {
        Clock clock = Clock.systemUTC();
        HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
        JwkKeys keys = new JwkKeys(URI.create(jwksUrl), http, clock);
        DpopAuthorizer.Config config = new DpopAuthorizer.Config(issuer, resource, clientId, scope, List.of(roles));
        return new DpopAuthorizer(keys, new DpopProofs(clock), config, clock);
    }

    @Bean
    FilterRegistrationBean<McpAuthFilter> mcpAuthFilter(DpopAuthorizer authorizer,
            @Value("${legi.auth.protect:/mcp}") String[] paths) {
        FilterRegistrationBean<McpAuthFilter> registration =
                new FilterRegistrationBean<>(new McpAuthFilter(authorizer));
        registration.setUrlPatterns(List.of(paths));
        registration.setName("eactesDpopAuth");
        return registration;
    }
}
