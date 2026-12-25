package fr.alex_app.mcp.api;

/** A Légifrance operation of the contract that this deployment does not serve (yet). */
public class NotImplementedException extends RuntimeException {

    public NotImplementedException(String operation) {
        super(operation);
    }
}
