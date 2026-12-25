package fr.alex_app.mcp.judilibre.local;

import java.util.Locale;

/**
 * ALEX_MCP_JUDILIBRE_BACKEND (docs/JUDILIBRE-importer.md §11), read at startup, never changed through the API:
 * live serves JUDILIBRE as is; shadow serves it too and compares, in the background, with the copy; local
 * serves the copy, falling back on live when it is stale or fails.
 */
public enum JudilibreBackend {
    LIVE, SHADOW, LOCAL;

    public static JudilibreBackend parse(String value, boolean index) {
        JudilibreBackend b;
        try {
            b = valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("ALEX_MCP_JUDILIBRE_BACKEND=" + value + " : live, shadow ou local attendu");
        }
        if (b != LIVE && !index) {
            throw new IllegalStateException("ALEX_MCP_JUDILIBRE_BACKEND=" + b.header()
                    + " demande l'index ES JUDILIBRE : ALEX_MCP_JUDILIBRE_INDEX=true (et l'index construit)");
        }
        return b;
    }

    /** The X-Judilibre-Backend value of this mode's configuration. */
    public String header() {
        return name().toLowerCase(Locale.ROOT);
    }
}
