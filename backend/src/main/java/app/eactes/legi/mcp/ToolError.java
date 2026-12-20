package app.eactes.legi.mcp;

/** Erreur d'un outil MCP rendue à l'assistant en résultat isError (message français, pas un plantage du serveur). */
public class ToolError extends RuntimeException {

    public ToolError(String message) {
        super(message);
    }
}
