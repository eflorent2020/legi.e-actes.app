package app.eactes.legi.judilibre;

/**
 * Les tables de la copie JUDILIBRE, toujours qualifiées par leur schéma : le search_path reste
 * {@code "$user", public} pour le code existant (docs/JUDILIBRE-importer.md §5, règles 1 à 3).
 */
public final class JudilibreTables {

    public static final String SCHEMA = "judilibre";

    public static final String RUN = SCHEMA + ".run";
    public static final String DECISION = SCHEMA + ".decision";
    public static final String TOMBSTONE = SCHEMA + ".tombstone";
    public static final String TAXONOMY = SCHEMA + ".taxonomy";
    public static final String SLICE = SCHEMA + ".slice";
    public static final String HISTORY = SCHEMA + ".history";
    public static final String SYNC_STATE = SCHEMA + ".sync_state";
    public static final String STATS_SNAPSHOT = SCHEMA + ".stats_snapshot";
    public static final String QUOTA_USAGE = SCHEMA + ".quota_usage";

    /** Le kind de search_outbox (schéma public) des décisions JUDILIBRE. */
    public static final String OUTBOX_KIND = "judilibre";

    private JudilibreTables() {
    }
}
