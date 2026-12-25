package fr.alex_app.mcp.judilibre;

/**
 * Les tables de la copie JUDILIBRE, toujours qualifiées par leur schéma : le search_path
 * ({@link fr.alex_app.mcp.Schemas#SEARCH_PATH}) ne contient que les tables Légifrance et techniques, et
 * {@code decision} existe dans les deux (docs/JUDILIBRE-importer.md §5, docs/DATAMODEL.md).
 */
public final class JudilibreTables {

    public static final String SCHEMA = fr.alex_app.mcp.Schemas.JUDILIBRE;

    public static final String RUN = SCHEMA + ".run";
    public static final String DECISION = SCHEMA + ".decision";
    public static final String TOMBSTONE = SCHEMA + ".tombstone";
    public static final String TAXONOMY = SCHEMA + ".taxonomy";
    public static final String SLICE = SCHEMA + ".slice";
    public static final String HISTORY = SCHEMA + ".history";
    public static final String SYNC_STATE = SCHEMA + ".sync_state";
    public static final String STATS_SNAPSHOT = SCHEMA + ".stats_snapshot";
    public static final String QUOTA_USAGE = SCHEMA + ".quota_usage";

    /** Le kind de search_outbox (schéma alex_mcp) des décisions JUDILIBRE. */
    public static final String OUTBOX_KIND = "judilibre";

    private JudilibreTables() {
    }
}
