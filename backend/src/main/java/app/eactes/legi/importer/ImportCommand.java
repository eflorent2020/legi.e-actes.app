package app.eactes.legi.importer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import app.eactes.legi.search.SearchIndexer;
import tools.jackson.databind.ObjectMapper;

/**
 * The importer's commands (profile "importer", see LegiApiApplication):
 * <ul>
 * <li>{@code sync}: the latest full dump if none was imported yet, then every newer daily delta, oldest first,
 *     downloaded into LEGI_DILA_DIR; then Elasticsearch (rebuild after a full import, else the outbox).
 * <li>{@code import <archive>…}: the given archives (file names in LEGI_DILA_DIR, or paths), then Elasticsearch.
 * <li>{@code reindex}: rebuild the Elasticsearch indices from Postgres.
 * <li>{@code search-sync}: apply the queued changes to Elasticsearch.
 * </ul>
 */
@Component
@Profile("importer")
class ImportCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ImportCommand.class);

    private final ArchiveImporter importer;
    private final DilaClient dila;
    private final SearchIndexer search;
    private final JdbcTemplate jdbc;
    private final Path dir;

    ImportCommand(DataSource dataSource, ObjectMapper json, SearchIndexer search, JdbcTemplate jdbc,
            @Value("${legi.dila.url}") String dilaUrl, @Value("${legi.dila.dir}") String dir,
            @Value("${legi.import.threads}") int threads) {
        this.importer = new ArchiveImporter(dataSource, json, threads);
        this.dila = new DilaClient(dilaUrl);
        this.search = search;
        this.jdbc = jdbc;
        this.dir = Path.of(dir);
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        List<String> a = args.getNonOptionArgs();
        switch (a.getFirst()) {
            case "sync" -> sync();
            case "import" -> {
                boolean full = false;
                for (String f : a.subList(1, a.size())) {
                    Path p = Files.exists(Path.of(f)) ? Path.of(f) : dir.resolve(f);
                    ArchiveImporter.Result r = importer.importArchive(p);
                    full |= !r.skipped() && f.contains("Freemium");
                }
                updateSearch(full);
            }
            case "reindex" -> search.rebuild();
            case "search-sync" -> search.sync();
            default -> throw new IllegalArgumentException("unknown command " + a.getFirst());
        }
    }

    private void sync() throws Exception {
        List<DilaArchive> available = dila.list();
        boolean fullImported = false;
        LocalDateTime last = lastDone();
        if (jdbc.queryForObject("SELECT count(*) FROM import_run WHERE kind = 'FULL' AND status = 'DONE'",
                Long.class) == 0) {
            DilaArchive full = available.stream().filter(x -> x.kind() == DilaArchive.Kind.FULL)
                    .reduce((x, y) -> y)
                    .orElseThrow(() -> new IllegalStateException("no full dump listed by DILA"));
            importer.importArchive(dila.download(full, dir));
            fullImported = true;
            last = lastDone();
        }
        LocalDateTime since = last;
        List<DilaArchive> deltas = available.stream()
                .filter(x -> x.kind() == DilaArchive.Kind.DELTA && x.timestamp().isAfter(since)).toList();
        log.info("{} new delta(s) since {}", deltas.size(), since);
        for (DilaArchive d : deltas) {
            importer.importArchive(dila.download(d, dir));
        }
        updateSearch(fullImported);
    }

    private void updateSearch(boolean rebuild) throws Exception {
        if (rebuild) {
            search.rebuild();
        } else {
            search.sync();
        }
    }

    private LocalDateTime lastDone() {
        Timestamp ts = jdbc.queryForObject("SELECT max(archive_ts) FROM import_run WHERE status = 'DONE'",
                Timestamp.class);
        return ts == null ? LocalDateTime.MIN : ts.toLocalDateTime();
    }
}
