package fr.alex_app.mcp.mcp;

import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Un outil MCP : nom, titre et description vus par l'assistant, paramètres déclarés une seule fois
 * ({@link Params} : schéma JSON + contrôle des arguments reçus) et exécution — texte renvoyé à
 * l'assistant, une exception devient un résultat en erreur (isError) lisible par lui.
 */
public record Tool(String name, String title, String description, Params params, Fn fn) {

    public interface Fn {
        String run(Map<String, Object> args) throws Exception;
    }

    /** Arguments contrôlés puis exécution. */
    public String run(JsonNode rawArgs) throws Exception {
        return fn.run(params.parse(rawArgs));
    }

    /** Entrée de « tools/list ». */
    public ObjectNode describe(ObjectMapper mapper) {
        ObjectNode tool = mapper.createObjectNode();
        tool.put("name", name);
        tool.put("title", title);
        tool.put("description", description);
        tool.set("inputSchema", params.inputSchema());
        return tool;
    }
}
