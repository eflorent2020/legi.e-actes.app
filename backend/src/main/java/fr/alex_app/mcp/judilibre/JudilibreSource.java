package fr.alex_app.mcp.judilibre;

import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * Where JUDILIBRE answers come from (docs/JUDILIBRE-importer.md §11): the live API on PISTE, or the local copy
 * (Postgres + Elasticsearch), which answers {@code /search}, {@code /decision}, {@code /taxonomy},
 * {@code /stats} and {@code /healthcheck} with the same JSON as the API.
 */
public interface JudilibreSource {

    /**
     * GET {@code path} (starting with « / », e.g. /search) with {@code query} (values: String, Number, Boolean or
     * List — repeated parameters; empty values ignored).
     */
    JsonNode get(String path, Map<String, ?> query);

    /** Where the last answer on this thread came from (« Source : … » of the MCP tools), or null if unknown. */
    default String lastSource() {
        return null;
    }
}
