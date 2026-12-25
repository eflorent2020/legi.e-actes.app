package fr.alex_app.mcp.auth;

/**
 * Refus d'accès d'un service (alex-app.fr DESIGN.md §2) : {@code 401} quand le jeton ou la preuve DPoP ne sont
 * pas conformes, {@code 403} quand le jeton est valable mais ne donne pas droit aux outils (scope, rôles).
 * Le motif détaille le contrôle échoué <em>pour le journal uniquement</em> : la réponse au client reste
 * générique, aucun élément ne dit lequel des sept contrôles a échoué.
 */
final class AccessDeniedException extends RuntimeException {

    private final int status;

    AccessDeniedException(int status, String reason) {
        super(reason);
        this.status = status;
    }

    static AccessDeniedException invalidToken(String reason) {
        return new AccessDeniedException(401, reason);
    }

    static AccessDeniedException insufficientScope(String reason) {
        return new AccessDeniedException(403, reason);
    }

    int status() {
        return status;
    }
}
