package app.eactes.legi.api;

/** An operation of the served contracts (Légifrance, JUDILIBRE) that this deployment does not serve (yet). */
public class NotImplementedException extends RuntimeException {

    public NotImplementedException(String operation) {
        super(operation);
    }
}
