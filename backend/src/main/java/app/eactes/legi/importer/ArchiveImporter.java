package app.eactes.legi.importer;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.ObjectMapper;

/**
 * Applies one DILA archive (LEGI or CAPP) to Postgres, streaming the .tar.gz (nothing is extracted to disk).
 *
 * <ul>
 * <li>A reader (the calling thread) walks the tar and hands each XML document to a pool of parser threads.
 * <li>A writer thread owns the connection and streams the rows with COPY, in document order.
 * <li>FULL (Freemium_legi_global_* / Freemium_capp_global_*): one transaction empties the tables of that
 *     dataset, drops their secondary indexes, COPYs into them, recreates the indexes and commits: readers
 *     keep the previous data until the commit. The tables of the other dataset are untouched.
 * <li>DELTA (LEGI_* / CAPP_*): COPY into temporary staging tables, then merge: each document of the delta
 *     replaces its copy (same id and fond), the liste_suppression_*.dat removes the copies it lists, and
 *     every touched article / text / decision is queued in search_outbox.
 * </ul>
 * Rows are keyed like the file's path: (id, fond, texte_dir). DILA ships ~15k documents twice (mostly
 * TNC_en_vigueur + TNC_non_vigueur); every copy is kept and the views *_courant pick the current one.
 */
public class ArchiveImporter {

    private static final Logger log = LoggerFactory.getLogger(ArchiveImporter.class);
    private static final List<Table> MAIN = List.of(Table.TEXTE_VERSION, Table.TEXTE_STRUCT, Table.SECTION_TA,
            Table.ARTICLE);
    private static final int MAX_LOGGED_ERRORS = 20;

    private final DataSource dataSource;
    private final DocMapper mapper;
    private final int threads;

    public ArchiveImporter(DataSource dataSource, ObjectMapper json, int threads) {
        this.dataSource = dataSource;
        this.mapper = new DocMapper(json);
        this.threads = Math.max(1, threads);
    }

    public record Result(String archive, boolean skipped, int files, int deleted, int failed, Duration duration) {
    }

    /** Imports the archive unless it is already recorded as DONE. */
    public Result importArchive(Path file) throws Exception {
        String name = file.getFileName().toString();
        DilaArchive archive = DilaArchive.parse(name)
                .orElseThrow(() -> new IllegalArgumentException("not a LEGI archive name: " + name));
        Instant start = Instant.now();
        long runId;
        try (Connection c = dataSource.getConnection()) {
            if (isDone(c, name)) {
                log.info("{}: already imported, skipped", name);
                return new Result(name, true, 0, 0, 0, Duration.ZERO);
            }
            runId = startRun(c, archive);
        }
        log.info("{}: {} {} import started (run {}, {} parser threads)", name, archive.dataset(), archive.kind(),
                runId, threads);
        try {
            Counts counts = load(file, archive, runId);
            Duration d = Duration.between(start, Instant.now());
            log.info("{}: done in {} s: {} documents, {} deleted, {} failed", name, d.toSeconds(), counts.files,
                    counts.deleted, counts.failed.get());
            return new Result(name, false, counts.files, counts.deleted, counts.failed.get(), d);
        } catch (Exception e) {
            try (Connection c = dataSource.getConnection();
                    PreparedStatement ps = c.prepareStatement(
                            "UPDATE import_run SET status = 'FAILED', finished_at = now(), error = ? WHERE id = ?")) {
                ps.setString(1, String.valueOf(e));
                ps.setLong(2, runId);
                ps.executeUpdate();
            }
            throw e;
        }
    }

    private static final class Counts {
        int files;
        int deleted;
        final AtomicInteger failed = new AtomicInteger();
        final List<String> errors = new ArrayList<>();
    }

    private Counts load(Path file, DilaArchive archive, long runId) throws Exception {
        boolean full = archive.kind() == DilaArchive.Kind.FULL;
        boolean juri = archive.dataset() != DilaArchive.Dataset.LEGI;
        String fond = archive.dataset().name().toLowerCase(java.util.Locale.ROOT);   // capp / cass
        Counts counts = new Counts();
        List<String> deletions = new ArrayList<>();
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                st.execute("SET LOCAL synchronous_commit = off");
                st.execute("SET LOCAL maintenance_work_mem = '1GB'");
                st.execute("SET LOCAL work_mem = '256MB'");
            }
            List<String> indexes = List.of();
            String prefix;
            if (full) {
                indexes = dropSecondaryIndexes(c, juri);
                if (juri) {
                    // scoped to the dataset's fond: a CASS full leaves the CAPP decisions alone
                    exec(c, "DELETE FROM search_outbox WHERE kind = 'decision' AND doc_id IN "
                            + "(SELECT fond || ':' || texte_dir || ':' || id FROM decision WHERE fond = '" + fond
                            + "')");
                    exec(c, "DELETE FROM decision_lien WHERE source_fond = '" + fond + "'");
                    exec(c, "DELETE FROM decision WHERE fond = '" + fond + "'");
                } else {
                    exec(c, "TRUNCATE texte_version, texte_struct, section_ta, article, structure_item, lien, "
                            + "eli_version, eli_alias");
                    exec(c, "DELETE FROM search_outbox WHERE kind IN ('article', 'texte')");
                }
                prefix = "";
            } else {
                for (Table t : Table.values()) {
                    exec(c, "CREATE TEMP TABLE stg_" + t.name + " (LIKE " + t.name + " INCLUDING DEFAULTS) ON COMMIT DROP");
                }
                prefix = "stg_";
            }
            stream(file, c.unwrap(PGConnection.class).getCopyAPI(), prefix, runId, counts, deletions);
            if (!full) {
                // Deletions first: a file shipped again in the same delta wins over its deletion.
                counts.deleted = applyDeletions(c, deletions);
                merge(c, juri);
            }
            if (!juri) {
                refreshCourant(c);
            }
            if (full) {
                for (String ddl : indexes) {
                    log.info("recreating {}", ddl.replaceAll(" ON .*", ""));
                    exec(c, ddl);
                }
            }
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE import_run SET status = 'DONE', finished_at = now(), files = ?, deleted = ?, failed = ?,
                           error = ? WHERE id = ?""")) {
                ps.setInt(1, counts.files);
                ps.setInt(2, counts.deleted);
                ps.setInt(3, counts.failed.get());
                ps.setString(4, counts.errors.isEmpty() ? null : String.join("\n", counts.errors));
                ps.setLong(5, runId);
                ps.executeUpdate();
            }
            c.commit();
        }
        if (full) {
            try (Connection c = dataSource.getConnection()) {
                exec(c, "ANALYZE");
            }
        }
        return counts;
    }

    /** Reader: tar entries -> parser pool -> ordered futures -> writer thread (COPY). */
    private void stream(Path file, CopyManager copy, String prefix, long runId, Counts counts, List<String> deletions)
            throws Exception {
        Map<Table, CopyBuffer> buffers = new EnumMap<>(Table.class);
        for (Table t : Table.values()) {
            buffers.put(t, new CopyBuffer(prefix + t.name, t.columns));
        }
        Future<List<Row>> end = CompletableFuture.completedFuture(null);
        BlockingQueue<Future<List<Row>>> queue = new ArrayBlockingQueue<>(threads * 256);
        AtomicReference<Exception> writerError = new AtomicReference<>();
        Thread writer = Thread.ofPlatform().name("legi-copy").start(() -> {
            Set<String> seen = new HashSet<>();
            try {
                while (true) {
                    Future<List<Row>> f = queue.take();
                    if (f == end) {
                        break;
                    }
                    List<Row> rows = f.get();
                    if (rows.isEmpty() || !seen.add(key(rows.getFirst()))) {
                        continue;   // unparseable, or the same file twice in one archive: first one wins
                    }
                    for (Row r : rows) {
                        CopyBuffer b = buffers.get(r.table());
                        for (Object v : r.values()) {
                            switch (v) {
                                case null -> b.col((String) null);
                                case String s -> b.col(s);
                                case Integer i -> b.col(i);
                                case Long l -> b.col(l);
                                case java.time.LocalDate d -> b.col(d);
                                case List<?> list -> b.array(list.stream().map(Object::toString).toList());
                                default -> b.col(v.toString());
                            }
                        }
                        b.endRow(copy);
                    }
                }
                for (CopyBuffer b : buffers.values()) {
                    b.flush(copy);
                }
            } catch (Exception e) {
                writerError.set(e);
                queue.clear();
            }
        });

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        long lastLog = System.nanoTime();
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file), 1 << 20);
                TarArchiveInputStream tar = new TarArchiveInputStream(new GzipCompressorInputStream(in))) {
            TarArchiveEntry e;
            while ((e = tar.getNextEntry()) != null) {
                if (writerError.get() != null) {
                    break;
                }
                String name = e.getName();
                if (e.isSymbolicLink()) {
                    String target = e.getLinkName();
                    DilaPath.eliAlias(name).ifPresent(alias -> put(queue, CompletableFuture.completedFuture(
                            List.of(new Row(Table.ELI_ALIAS, new Object[] { alias, target })))));
                    continue;
                }
                if (!e.isFile()) {
                    continue;
                }
                DilaPath path = DilaPath.of(name);
                if (path.kind() == DilaPath.Kind.DELETION_LIST) {
                    new String(tar.readAllBytes(), StandardCharsets.UTF_8).lines()
                            .map(String::strip).filter(l -> !l.isEmpty()).forEach(deletions::add);
                    continue;
                }
                if (path.kind() == DilaPath.Kind.OTHER) {
                    continue;
                }
                byte[] xml = tar.readAllBytes();
                if (path.kind() == DilaPath.Kind.ELI_VERSIONS && xml.length == 0) {
                    continue;   // DILA ships ~100 empty versions.xml: no version listed
                }
                counts.files++;
                put(queue, pool.submit(() -> parse(path, name, xml, runId, counts)));
                if (System.nanoTime() - lastLog > 30_000_000_000L) {
                    lastLog = System.nanoTime();
                    log.info("{}: {} documents read", file.getFileName(), counts.files);
                }
            }
        } finally {
            put(queue, end);
            pool.shutdown();
            writer.join();
        }
        if (writerError.get() != null) {
            throw writerError.get();
        }
        for (CopyBuffer b : buffers.values()) {
            log.info("  {}: {} rows", b.table(), b.rows());
        }
    }

    private List<Row> parse(DilaPath path, String name, byte[] xml, long runId, Counts counts) {
        try {
            return mapper.rows(path, XmlReader.parse(xml), runId);
        } catch (Exception ex) {
            int n = counts.failed.incrementAndGet();
            String msg = name + ": " + ex.getMessage();
            if (n <= MAX_LOGGED_ERRORS) {
                log.warn("skipped {}", msg);
                synchronized (counts.errors) {
                    counts.errors.add(msg);
                }
            }
            return List.of();
        }
    }

    /** Identity of a document: its main row's table + id (+ fond). */
    private static String key(Row main) {
        Object[] v = main.values();
        return switch (main.table()) {
            case ELI_VERSION, ELI_ALIAS -> main.table() + "|" + v[0];
            default -> main.table() + "|" + v[0] + "|" + v[1] + "|" + v[2];
        };
    }

    private static void put(BlockingQueue<Future<List<Row>>> queue, Future<List<Row>> f) {
        try {
            queue.put(f);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ie);
        }
    }

    /** DELTA: staged documents replace their copy (same id, fond, texte_dir); children follow their parent. */
    private static void merge(Connection c, boolean juri) throws SQLException {
        if (juri) {
            exec(c, """
                    DELETE FROM decision_lien l USING (SELECT id, fond, texte_dir FROM stg_decision) d
                    WHERE l.source_id = d.id AND l.source_fond = d.fond AND l.source_dir = d.texte_dir""");
            exec(c, """
                    DELETE FROM decision x USING stg_decision s
                    WHERE x.id = s.id AND x.fond = s.fond AND x.texte_dir = s.texte_dir""");
            exec(c, "INSERT INTO decision SELECT * FROM stg_decision");
            exec(c, "INSERT INTO decision_lien SELECT * FROM stg_decision_lien");
            exec(c, """
                    INSERT INTO search_outbox (doc_id, kind)
                    SELECT fond || ':' || texte_dir || ':' || id, 'decision' FROM stg_decision
                    ON CONFLICT (doc_id) DO UPDATE SET enqueued_at = clock_timestamp()""");
            return;
        }
        exec(c, """
                DELETE FROM structure_item s USING (SELECT id, fond, texte_dir FROM stg_texte_struct
                                                    UNION ALL SELECT id, fond, texte_dir FROM stg_section_ta) d
                WHERE s.parent_id = d.id AND s.parent_fond = d.fond AND s.parent_dir = d.texte_dir""");
        exec(c, """
                DELETE FROM lien l USING (SELECT id, fond, texte_dir FROM stg_article
                                          UNION ALL SELECT id, fond, texte_dir FROM stg_texte_version) d
                WHERE l.source_id = d.id AND l.source_fond = d.fond AND l.source_dir = d.texte_dir""");
        for (Table t : MAIN) {
            exec(c, "DELETE FROM " + t.name + " x USING stg_" + t.name
                    + " s WHERE x.id = s.id AND x.fond = s.fond AND x.texte_dir = s.texte_dir");
            exec(c, "INSERT INTO " + t.name + " SELECT * FROM stg_" + t.name);
        }
        exec(c, "INSERT INTO structure_item SELECT * FROM stg_structure_item");
        exec(c, "INSERT INTO lien SELECT * FROM stg_lien");
        exec(c, "DELETE FROM eli_version e USING (SELECT DISTINCT eli FROM stg_eli_version) s WHERE e.eli = s.eli");
        exec(c, "INSERT INTO eli_version SELECT * FROM stg_eli_version");
        exec(c, """
                INSERT INTO eli_alias SELECT * FROM stg_eli_alias
                ON CONFLICT (alias) DO UPDATE SET target = EXCLUDED.target""");
        exec(c, """
                INSERT INTO search_outbox (doc_id, kind)
                SELECT id, 'article' FROM stg_article UNION SELECT id, 'texte' FROM stg_texte_version
                ON CONFLICT (doc_id) DO UPDATE SET enqueued_at = clock_timestamp()""");
    }

    /**
     * Maintains the {@code courant} flag (one current copy per id, see V2__courant_flag.sql): copies of the ids
     * present several times are ranked (text modified last, then the *_non_vigueur copy, then texte_dir), and a
     * copy left alone (its twin deleted) becomes current again. New rows are inserted as current.
     */
    private static void refreshCourant(Connection c) throws SQLException {
        exec(c, """
                CREATE TEMP TABLE texte_modif ON COMMIT DROP AS
                SELECT texte_dir, fond, max(derniere_modification) AS modif FROM texte_version GROUP BY 1, 2""");
        exec(c, "CREATE INDEX ON texte_modif (texte_dir, fond)");
        for (Table t : MAIN) {
            String modif = t == Table.TEXTE_VERSION ? "x.derniere_modification"
                    : "(SELECT m.modif FROM texte_modif m WHERE m.texte_dir = x.texte_dir AND m.fond = x.fond)";
            exec(c, "WITH r AS (SELECT x.id, x.fond, x.texte_dir, row_number() OVER (PARTITION BY x.id ORDER BY "
                    + modif + " DESC NULLS LAST, (x.fond LIKE '%non_vigueur') DESC, x.texte_dir DESC) = 1 AS cur "
                    + "FROM " + t.name + " x WHERE x.id IN (SELECT id FROM " + t.name + " GROUP BY id HAVING count(*) > 1)) "
                    + "UPDATE " + t.name + " y SET courant = r.cur FROM r "
                    + "WHERE y.id = r.id AND y.fond = r.fond AND y.texte_dir = r.texte_dir AND y.courant <> r.cur");
            exec(c, "UPDATE " + t.name + " y SET courant = true WHERE NOT y.courant AND NOT EXISTS ("
                    + "SELECT 1 FROM " + t.name + " z WHERE z.id = y.id AND (z.fond, z.texte_dir) <> (y.fond, y.texte_dir))");
        }
    }

    /** liste_suppression_legi.dat: paths of documents to remove; exactly that file's row is removed. */
    private static int applyDeletions(Connection c, List<String> paths) throws SQLException {
        if (paths.isEmpty()) {
            return 0;
        }
        exec(c, "CREATE TEMP TABLE stg_deletion (kind text, id text, fond text, texte_dir text) ON COMMIT DROP");
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO stg_deletion VALUES (?, ?, ?, ?)")) {
            for (String p : paths) {
                DilaPath lp = DilaPath.of(p);
                if (lp.id() == null) {
                    log.warn("deletion of an unrecognised path ignored: {}", p);
                    continue;
                }
                ps.setString(1, lp.kind().name());
                ps.setString(2, lp.id());
                ps.setString(3, lp.fond());
                ps.setString(4, lp.texteDir());
                ps.addBatch();
            }
            ps.executeBatch();
        }
        int deleted = 0;
        deleted += update(c, """
                DELETE FROM article x USING stg_deletion d
                WHERE d.kind = 'ARTICLE' AND x.id = d.id AND x.fond = d.fond AND x.texte_dir = d.texte_dir""");
        deleted += update(c, """
                DELETE FROM section_ta x USING stg_deletion d
                WHERE d.kind = 'SECTION_TA' AND x.id = d.id AND x.fond = d.fond AND x.texte_dir = d.texte_dir""");
        deleted += update(c, """
                DELETE FROM texte_version x USING stg_deletion d
                WHERE d.kind = 'TEXTE_VERSION' AND x.id = d.id AND x.fond = d.fond AND x.texte_dir = d.texte_dir""");
        deleted += update(c, """
                DELETE FROM texte_struct x USING stg_deletion d
                WHERE d.kind = 'TEXTE_STRUCT' AND x.id = d.id AND x.fond = d.fond AND x.texte_dir = d.texte_dir""");
        deleted += update(c, """
                DELETE FROM decision x USING stg_deletion d
                WHERE d.kind = 'DECISION' AND x.id = d.id AND x.fond = d.fond AND x.texte_dir = d.texte_dir""");
        exec(c, """
                DELETE FROM decision_lien l USING stg_deletion d
                WHERE d.kind = 'DECISION' AND l.source_id = d.id AND l.source_fond = d.fond
                  AND l.source_dir = d.texte_dir""");
        exec(c, """
                DELETE FROM lien l USING stg_deletion d
                WHERE d.kind IN ('ARTICLE', 'TEXTE_VERSION') AND l.source_id = d.id AND l.source_fond = d.fond
                  AND l.source_dir = d.texte_dir""");
        exec(c, """
                DELETE FROM structure_item s USING stg_deletion d
                WHERE d.kind IN ('SECTION_TA', 'TEXTE_STRUCT') AND s.parent_id = d.id AND s.parent_fond = d.fond
                  AND s.parent_dir = d.texte_dir""");
        exec(c, """
                INSERT INTO search_outbox (doc_id, kind)
                SELECT CASE WHEN kind = 'DECISION' THEN fond || ':' || texte_dir || ':' || id ELSE id END,
                       CASE kind WHEN 'ARTICLE' THEN 'article' WHEN 'DECISION' THEN 'decision'
                                 ELSE 'texte' END FROM stg_deletion
                WHERE kind IN ('ARTICLE', 'TEXTE_VERSION', 'DECISION')
                ON CONFLICT (doc_id) DO UPDATE SET enqueued_at = clock_timestamp()""");
        return deleted;
    }

    /** Secondary (non-constraint) indexes of the dataset's tables: dropped for a FULL load, returned. */
    private static List<String> dropSecondaryIndexes(Connection c, boolean juri) throws SQLException {
        List<String> ddl = new ArrayList<>();
        List<String> names = new ArrayList<>();
        String tables = juri ? "'decision', 'decision_lien'"
                : "'texte_version', 'texte_struct', 'section_ta', 'article', 'structure_item', 'lien', "
                        + "'eli_version', 'eli_alias'";
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                "SELECT i.indexname, i.indexdef FROM pg_indexes i"
                        + " WHERE i.schemaname = current_schema() AND i.tablename IN (" + tables + ")"
                        + " AND NOT EXISTS (SELECT 1 FROM pg_constraint k WHERE k.conname = i.indexname)")) {
            while (rs.next()) {
                names.add(rs.getString(1));
                ddl.add(rs.getString(2));
            }
        }
        for (String n : names) {
            exec(c, "DROP INDEX " + n);
        }
        return ddl;
    }

    private static boolean isDone(Connection c, String archive) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM import_run WHERE archive = ? AND status = 'DONE'")) {
            ps.setString(1, archive);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** RUNNING row for the archive (a FAILED or interrupted one is reused). */
    private static long startRun(Connection c, DilaArchive a) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO import_run (archive, kind, archive_ts, dataset, status) VALUES (?, ?, ?, ?, 'RUNNING')
                ON CONFLICT (archive) DO UPDATE SET status = 'RUNNING', started_at = now(), finished_at = NULL,
                    error = NULL
                RETURNING id""")) {
            ps.setString(1, a.fileName());
            ps.setString(2, a.kind().name());
            ps.setTimestamp(3, Timestamp.valueOf(a.timestamp()));
            ps.setString(4, a.dataset().name());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private static int update(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            return st.executeUpdate(sql);
        }
    }
}
