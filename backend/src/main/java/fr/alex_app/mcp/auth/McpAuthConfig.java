package fr.alex_app.mcp.auth;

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
 * ({@code alex.alex_mcp.auth.protect}, {@code /mcp} par défaut).
 *
 * Tout vient de la configuration ({@code alex.alex_mcp.auth.*}, variables {@code ALEX_MCP_AUTH_*}) ; les valeurs par défaut
 * d'application.yml sont celles de la production : émetteur {@code https://api.e-actes.app}, ressource
 * {@code https://mcp.e-actes.app} (l'audience du jeton), scope {@code mcp:tools}, client
 * {@code eactes-desktop}, rôles {@code CUSTOMER} et {@code FREEBIE} ; en Bearer, le client {@code eactes-assistant}
 * ({@code alex.alex_mcp.auth.bearer-client-ids}, vide = DPoP seulement).
 */
@Configuration
class McpAuthConfig {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    @Bean
    DpopAuthorizer eactesAuthorizer(
            @Value("${alex.alex_mcp.auth.jwks-url}") String jwksUrl,
            @Value("${alex.alex_mcp.auth.issuer}") String issuer,
            @Value("${alex.alex_mcp.auth.resource}") String resource,
            @Value("${alex.alex_mcp.auth.client-id}") String clientId,
            @Value("${alex.alex_mcp.auth.bearer-client-ids:}") String[] bearerClientIds,
            @Value("${alex.alex_mcp.auth.scope}") String scope,
            @Value("${alex.alex_mcp.auth.roles}") String[] roles) {
        Clock clock = Clock.systemUTC();
        HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
        JwkKeys keys = new JwkKeys(URI.create(jwksUrl), http, clock);
        DpopAuthorizer.Config config = new DpopAuthorizer.Config(issuer, resource, clientId, scope, List.of(roles),
                java.util.Arrays.stream(bearerClientIds).map(String::strip).filter(s -> !s.isEmpty()).toList());
        return new DpopAuthorizer(keys, new DpopProofs(clock), config, clock);
    }

    @Bean
    FilterRegistrationBean<McpAuthFilter> mcpAuthFilter(DpopAuthorizer authorizer,
            @Value("${alex.alex_mcp.auth.protect:/mcp}") String[] paths) {
        FilterRegistrationBean<McpAuthFilter> registration =
                new FilterRegistrationBean<>(new McpAuthFilter(authorizer));
        registration.setUrlPatterns(List.of(paths));
        registration.setName("eactesDpopAuth");
        return registration;
    }
}
