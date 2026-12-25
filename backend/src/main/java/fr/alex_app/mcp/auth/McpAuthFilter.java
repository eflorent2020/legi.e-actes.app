package fr.alex_app.mcp.auth;

import java.io.IOException;
import java.util.Collections;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Barre les routes qu'on lui déclare (le serveur MCP : {@code POST /mcp}) jusqu'à ce que la requête présente un
 * jeton d'accès e-actes et sa preuve DPoP conformes ({@link DpopAuthorizer}, e-actes.app/DESIGN.md §2).
 *
 * Réponse à un refus : {@code 401} avec {@code WWW-Authenticate: DPoP error="invalid_token", algs="ES256"} —
 * aucune indication du contrôle qui a échoué —, {@code 403} avec {@code error="insufficient_scope"} quand le
 * jeton est valable mais n'autorise pas ce service. {@code GET /mcp} (la carte de visite) et {@code OPTIONS}
 * (le prévol CORS) restent publics : un navigateur ne met jamais d'en-tête d'authentification dans un prévol.
 * Les autres routes déclarées (ex. {@code /judilibre-copie/*}) sont barrées pour toute méthode sauf OPTIONS.
 *
 * Le principal accepté est posé en attribut de requête ({@link AuthPrincipal}) : les journaux et les quotas y
 * lisent {@code sub} et {@code sid}, jamais le jeton ni la preuve.
 */
public final class McpAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(McpAuthFilter.class);

    private static final String DENIED = """
            {"error":"invalid_token","error_description":"Ce serveur MCP demande un jeton d'accès e-actes lié à \
            une clé DPoP : en-têtes « Authorization: DPoP <jeton> » et « DPoP <preuve> ». Voir GET /mcp et \
            https://www.e-actes.app."}""";

    private static final String FORBIDDEN = """
            {"error":"insufficient_scope","error_description":"Jeton e-actes valable, mais sans le scope de ce \
            service ou sans rôle admis sur ce compte."}""";

    private final DpopAuthorizer authorizer;
    private final String scope;

    McpAuthFilter(DpopAuthorizer authorizer) {
        this.authorizer = authorizer;
        this.scope = authorizer.scope();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String method = request.getMethod();
        boolean mcp = request.getRequestURI().substring(request.getContextPath().length()).startsWith("/mcp");
        if ("OPTIONS".equals(method) || (mcp && !"POST".equals(method))) {
            chain.doFilter(request, response);
            return;
        }
        try {
            AuthPrincipal principal = authorizer.authenticate(request.getHeader("Authorization"),
                    Collections.list(request.getHeaders("DPoP")), request.getMethod(), externalUrl(request));
            request.setAttribute(AuthPrincipal.ATTRIBUTE, principal);
            chain.doFilter(request, response);
        } catch (AccessDeniedException e) {
            // le motif reste côté serveur : la réponse ne dit pas quel contrôle a échoué
            log.debug("refusé ({}): {}", e.status(), e.getMessage());
            deny(response, e.status());
        }
    }

    private void deny(HttpServletResponse response, int status) {
        response.setStatus(status);
        response.setHeader("Cache-Control", "no-store");
        // deux défis (RFC 9110 §11.6.1) : DPoP pour l'app de bureau, Bearer pour les assistants MCP (Claude Code…) (client eactes-assistant)
        response.setHeader("WWW-Authenticate", status == 403
                ? "DPoP error=\"insufficient_scope\", scope=\"" + scope + "\", algs=\"ES256\""
                : "DPoP error=\"invalid_token\", algs=\"ES256\"");
        response.addHeader("WWW-Authenticate", status == 403
                ? "Bearer error=\"insufficient_scope\", scope=\"" + scope + "\""
                : "Bearer error=\"invalid_token\"");
        response.setContentType("application/json;charset=UTF-8");
        try {
            response.getWriter().write(status == 403 ? FORBIDDEN : DENIED);
        } catch (IOException e) {
            log.debug("réponse de refus non écrite: {}", e.toString());
        }
    }

    /**
     * L'URL que le client a vue — {@code htu} de sa preuve, sans query ni fragment. Derrière Caddy,
     * {@code forward-headers-strategy: framework} remet le schéma et l'hôte de l'extérieur.
     */
    static String externalUrl(HttpServletRequest request) {
        StringBuffer url = request.getRequestURL();
        int query = url.indexOf("?");
        return query < 0 ? url.toString() : url.substring(0, query);
    }
}
