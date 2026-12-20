package app.eactes.legi.importer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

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
 * <li>{@code reimport}: fresh full re-import — the latest full dump in LEGI_DILA_DIR and every delta newer
 *     than it are applied again (the chronology is reset first), then Elasticsearch is rebuilt.</li>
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
            case "reimport" -> reimport();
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

    /**
     * Fresh full re-import (e.g. after an importer fix that changes the stored data): reset the
     * chronology so no archive is skipped, apply the plan, rebuild the search index. The FULL flow
     * empties and refills the tables in one transaction, so the API keeps serving the old data
     * until it commits; each delta commits in turn. The archives must already be in LEGI_DILA_DIR
     * (a previous {@code sync} downloaded them).
     */
    private void reimport() throws Exception {
        Plan plan = plan(dir);
        int reset = jdbc.update(
                "UPDATE import_run SET status = 'FAILED', error = 'reset by reimport' WHERE status = 'DONE'");
        log.info("reimport: {} archive(s) reset; applying {} then {} delta(s)", reset, plan.full().fileName(),
                plan.deltas().size());
        importer.importArchive(dir.resolve(plan.full().fileName()));
        for (DilaArchive d : plan.deltas()) {
            importer.importArchive(dir.resolve(d.fileName()));
        }
        updateSearch(true);
    }

    /** The reimport plan of a DILA directory: its latest full dump, then every delta newer than it. */
    record Plan(DilaArchive full, List<DilaArchive> deltas) {
    }

    static Plan plan(Path dir) throws java.io.IOException {
        DilaArchive full = null;
        List<DilaArchive> deltas = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.toList()) {
                Optional<DilaArchive> parsed = DilaArchive.parse(p.getFileName().toString());
                if (parsed.isEmpty()) {
                    continue;
                }
                DilaArchive a = parsed.get();
                if (a.kind() == DilaArchive.Kind.FULL) {
                    if (full == null || a.timestamp().isAfter(full.timestamp())) {
                        full = a;
                    }
                } else {
                    deltas.add(a);
                }
            }
        }
        if (full == null) {
            throw new IllegalStateException("no full dump (Freemium_legi_global_*) in " + dir
                    + " — download it first (or run sync on a fresh database)");
        }
        DilaArchive f = full;
        List<DilaArchive> newer = deltas.stream().filter(d -> d.timestamp().isAfter(f.timestamp()))
                .sorted(Comparator.naturalOrder()).toList();
        return new Plan(f, newer);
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
