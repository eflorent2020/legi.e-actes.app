package app.eactes.legi.judilibre;

import java.time.Instant;

/**
 * Pause quota : un arrêt propre, pas une erreur. La commande enregistre la pause, garde ses curseurs et sort
 * avec le code 75 (docs/JUDILIBRE-importer.md §4, « Pause quota et reprise »).
 *
 * @param shared vrai quand PISTE a refusé (fenêtre commune à l'application) : l'autre commande respecte aussi
 *               la pause ; faux pour un budget propre ou la réserve, qui ne concernent que {@code scope}
 */
public class QuotaPauseException extends RuntimeException {

    private final Scope scope;
    private final Instant until;
    private final String reason;
    private final boolean shared;

    public QuotaPauseException(Scope scope, Instant until, String reason, boolean shared) {
        super("JUDILIBRE " + scope.db() + " en pause quota jusqu'à " + until + " (" + reason + ")");
        this.scope = scope;
        this.until = until;
        this.reason = reason;
        this.shared = shared;
    }

    public Scope scope() {
        return scope;
    }

    public Instant until() {
        return until;
    }

    public String reason() {
        return reason;
    }

    public boolean shared() {
        return shared;
    }
}
