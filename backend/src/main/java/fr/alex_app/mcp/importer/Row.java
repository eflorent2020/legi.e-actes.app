package fr.alex_app.mcp.importer;

/**
 * One row for one table, built by a parser thread and written by the importer thread. Values are
 * String, Integer, java.time.LocalDate, java.util.List&lt;String&gt; (arrays) or null; jsonb columns are
 * passed as serialized JSON strings.
 */
record Row(Table table, Object[] values) {
}
