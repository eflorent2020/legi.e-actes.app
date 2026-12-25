package app.eactes.legi;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;

/**
 * The Postgres schemas of this service (docs/DATAMODEL.md). The LEGI tables and the technical ones are read
 * unqualified through the search_path; the JUDILIBRE tables are always qualified ({@code JudilibreTables}).
 * {@code application.yml} repeats these names (search_path, Flyway).
 */
public final class Schemas {

    /** Légifrance from the DILA archives (LEGI, CASS, CAPP). */
    public static final String LEGI = "alex_mcp_legi";
    /** The local copy of JUDILIBRE. */
    public static final String JUDILIBRE = "alex_mcp_judilibre";
    /** Flyway history and the other technical tables (import_run, search_outbox, search_rebuild). */
    public static final String CORE = "alex_mcp";

    /** The search_path of every connection (pgjdbc {@code currentSchema}). */
    public static final String SEARCH_PATH = LEGI + "," + CORE;

    private Schemas() {
    }

    /** Flyway as the application runs it: the history in {@link #CORE}, the three schemas created. */
    public static FluentConfiguration flyway(DataSource dataSource) {
        return Flyway.configure().dataSource(dataSource).defaultSchema(CORE).schemas(CORE, LEGI, JUDILIBRE);
    }
}
