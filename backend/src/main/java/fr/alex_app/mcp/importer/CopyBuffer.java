package fr.alex_app.mcp.importer;

import java.io.IOException;
import java.io.StringReader;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

import org.postgresql.copy.CopyManager;

/**
 * Rows of one table in PostgreSQL COPY text format, sent with {@code COPY … FROM STDIN} when the buffer is
 * large enough. Not thread-safe: one importer thread owns every buffer and the connection.
 */
final class CopyBuffer {

    private static final int FLUSH_CHARS = 8 * 1024 * 1024;

    private final String table;
    private final String copySql;
    private final StringBuilder buf = new StringBuilder(FLUSH_CHARS + 1024);
    private boolean rowStarted;
    private long rows;

    CopyBuffer(String table, List<String> columns) {
        this.table = table;
        this.copySql = "COPY " + table + " (" + String.join(", ", columns) + ") FROM STDIN";
    }

    String table() {
        return table;
    }

    long rows() {
        return rows;
    }

    CopyBuffer col(String v) {
        sep();
        if (v == null) {
            buf.append("\\N");
        } else {
            escape(v);
        }
        return this;
    }

    CopyBuffer col(LocalDate d) {
        return col(d == null ? null : d.toString());
    }

    CopyBuffer col(Integer i) {
        return col(i == null ? null : i.toString());
    }

    CopyBuffer col(long l) {
        return col(Long.toString(l));
    }

    /** A text[] / date[] value. */
    CopyBuffer array(List<String> values) {
        if (values == null || values.isEmpty()) {
            return col((String) null);
        }
        StringBuilder a = new StringBuilder("{");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                a.append(',');
            }
            a.append('"').append(values.get(i).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
        return col(a.append('}').toString());
    }

    void endRow(CopyManager copy) throws SQLException, IOException {
        buf.append('\n');
        rowStarted = false;
        rows++;
        if (buf.length() >= FLUSH_CHARS) {
            flush(copy);
        }
    }

    void flush(CopyManager copy) throws SQLException, IOException {
        if (buf.isEmpty()) {
            return;
        }
        copy.copyIn(copySql, new StringReader(buf.toString()));
        buf.setLength(0);
    }

    private void sep() {
        if (rowStarted) {
            buf.append('\t');
        }
        rowStarted = true;
    }

    private void escape(String v) {
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            switch (c) {
                case '\\' -> buf.append("\\\\");
                case '\n' -> buf.append("\\n");
                case '\r' -> buf.append("\\r");
                case '\t' -> buf.append("\\t");
                case '\0' -> { }   // not storable in text columns
                default -> buf.append(c);
            }
        }
    }
}
