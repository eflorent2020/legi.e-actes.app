package fr.alex_app.mcp.auth;

import jakarta.servlet.http.HttpServletRequest;

/**
 * L'identité d'un appel autorisé, telle que la design des services la rend lisible (alex-app.fr DESIGN.md §2.7) :
 * {@code sub} = l'utilisateur (UUID), {@code sid} = l'appareil (le grant). Le jeton et la preuve DPoP ne sont
 * jamais conservés ni journalisés.
 */
public record AuthPrincipal(String subject, String device) {

    /** Attribut de requête posé par {@link McpAuthFilter} après vérification du jeton et de la preuve. */
    public static final String ATTRIBUTE = "fr.alex_app.mcp.auth.principal";

    /** Le principal de la requête ; {@code null} quand la route est publique (carte GET /mcp, prévol CORS). */
    public static AuthPrincipal from(HttpServletRequest request) {
        Object value = request.getAttribute(ATTRIBUTE);
        return value instanceof AuthPrincipal principal ? principal : null;
    }
}
