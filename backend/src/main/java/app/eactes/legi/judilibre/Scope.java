package app.eactes.legi.judilibre;

/**
 * Qui appelle PISTE : l'import complet ou le delta (avec les contrôles). Chacun a son budget et sa pause, pour
 * qu'une pause de l'import ne bloque jamais le delta (docs/JUDILIBRE-importer.md §4).
 */
public enum Scope {
    FULL("full"),
    DELTA("delta");

    private final String db;

    Scope(String db) {
        this.db = db;
    }

    /** La valeur de alex_mcp_judilibre.quota_usage.scope. */
    public String db() {
        return db;
    }
}
