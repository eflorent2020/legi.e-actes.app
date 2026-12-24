package app.eactes.legi.importer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

import javax.sql.DataSource;

/**
 * Une seule commande d'importeur à la fois (docs/JUDILIBRE-importer.md §4, règle 10) : verrou consultatif
 * Postgres de session, tenu sur une connexion dédiée pendant toute la commande. La commande suivante attend
 * (jusqu'à {@code lock_timeout}) ; pendant qu'elle attend, elle est visible dans pg_locks, ce qui permet à
 * l'import complet de lui céder la place entre deux tranches ({@link #waiters()}).
 */
final class ImporterLock implements AutoCloseable {

    /** « LEGIMPRT » : la clé du verrou, commune à toutes les commandes. */
    static final long KEY = 0x4C4547494D505254L;

    private final Connection connection;
    private boolean held;

    ImporterLock(DataSource dataSource) throws SQLException {
        this.connection = dataSource.getConnection();
        this.connection.setAutoCommit(true);
    }

    /** Attend le verrou au plus {@code max} ; faux si le délai est écoulé (la commande sort alors en 75). */
    boolean acquire(Duration max) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("SET lock_timeout = '" + Math.max(1, max.toMillis()) + "ms'");
            st.execute("SELECT pg_advisory_lock(" + KEY + ")");
            held = true;
            return true;
        } catch (SQLException e) {
            if ("55P03".equals(e.getSQLState())) { // lock_not_available : délai écoulé
                return false;
            }
            throw e;
        } finally {
            try (Statement st = connection.createStatement()) {
                st.execute("SET lock_timeout = 0");
            }
        }
    }

    /** Vrai si une autre commande attend le verrou. */
    boolean waiters() {
        try (PreparedStatement ps = connection.prepareStatement("SELECT count(*) FROM pg_locks WHERE locktype = "
                + "'advisory' AND NOT granted AND classid::bigint = ? AND objid::bigint = ? AND objsubid = 1")) {
            ps.setLong(1, KEY >>> 32);
            ps.setLong(2, KEY & 0xFFFFFFFFL);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > 0;
            }
        } catch (SQLException e) {
            return false;
        }
    }

    @Override
    public void close() throws SQLException {
        if (connection.isClosed()) {
            return; // déjà fermé : idempotent
        }
        try {
            if (held) {
                try (Statement st = connection.createStatement()) {
                    st.execute("SELECT pg_advisory_unlock(" + KEY + ")");
                }
            }
        } finally {
            connection.close();
        }
    }
}
