package app.eactes.legi.importer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

import app.eactes.legi.importer.DilaArchive.Dataset;
import app.eactes.legi.search.SearchIndexer;
import tools.jackson.databind.ObjectMapper;

/**
 * The importer's commands (profile "importer", see LegiApiApplication):
 * <ul>
 * <li>{@code sync [legi|capp|cass]…}: every named dataset (default: all) — its latest full dump if none was
 *     imported yet, then every newer daily delta, oldest first, downloaded into LEGI_DILA_DIR; then
 *     Elasticsearch (rebuild after a full import, else the outbox). A dataset that fails does not stop
 *     the others; the command fails at the end.</li>
 * <li>{@code import <archive>…}: the given archives (file names in LEGI_DILA_DIR, or paths), then
 *     Elasticsearch for the datasets they belong to.</li>
 * <li>{@code reimport [legi|capp|cass]…}: fresh full re-import of the named datasets (default: all) — the
 *     latest full dump in LEGI_DILA_DIR and every delta newer than it are applied again (the dataset's
 *     chronology is reset first), then Elasticsearch is rebuilt.</li>
 * <li>{@code reindex}: rebuild the Elasticsearch indices from Postgres.
 * <li>{@code search-sync}: apply the queued changes to Elasticsearch.
 * </ul>
 */
@Component
@Profile("importer")
class ImportCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ImportCommand.class);

    private final ArchiveImporter importer;
    private final Map<Dataset, DilaClient> clients;
    private final SearchIndexer search;
    private final JdbcTemplate jdbc;
    private final Path dir;

    ImportCommand(DataSource dataSource, ObjectMapper json, SearchIndexer search, JdbcTemplate jdbc,
            @Value("${legi.dila.url}") String dilaUrl, @Value("${legi.capp.url}") String cappUrl,
            @Value("${legi.cass.url}") String cassUrl, @Value("${legi.dila.dir}") String dir,
            @Value("${legi.import.threads}") int threads) {
        this.importer = new ArchiveImporter(dataSource, json, threads);
        this.clients = Map.of(Dataset.LEGI, new DilaClient(dilaUrl), Dataset.CAPP, new DilaClient(cappUrl),
                Dataset.CASS, new DilaClient(cassUrl));
        this.search = search;
        this.jdbc = jdbc;
        this.dir = Path.of(dir);
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        List<String> a = args.getNonOptionArgs();
        switch (a.getFirst()) {
            case "sync" -> sync(datasets(a.subList(1, a.size())));
            case "import" -> {
                Set<Dataset> fulls = EnumSet.noneOf(Dataset.class);
                for (String f : a.subList(1, a.size())) {
                    Path p = Files.exists(Path.of(f)) ? Path.of(f) : dir.resolve(f);
                    DilaArchive archive = DilaArchive.parse(p.getFileName().toString())
                            .orElseThrow(() -> new IllegalArgumentException("not a DILA archive name: " + f));
                    ArchiveImporter.Result r = importer.importArchive(p);
                    if (!r.skipped() && archive.kind() == DilaArchive.Kind.FULL) {
                        fulls.add(archive.dataset());
                    }
                }
                search.update(fulls);
            }
            case "reimport" -> reimport(datasets(a.subList(1, a.size())));
            case "reindex" -> search.rebuild();
            case "search-sync" -> search.sync();
            default -> throw new IllegalArgumentException("unknown command " + a.getFirst());
        }
    }

    private static Set<Dataset> datasets(List<String> names) {
        if (names.isEmpty()) {
            return EnumSet.allOf(Dataset.class);
        }
        Set<Dataset> out = EnumSet.noneOf(Dataset.class);
        for (String n : names) {
            out.add(Dataset.valueOf(n.toUpperCase(java.util.Locale.ROOT)));
        }
        return out;
    }

    private void sync(Set<Dataset> wanted) throws Exception {
        List<Exception> failures = new ArrayList<>();
        Set<Dataset> fulls = EnumSet.noneOf(Dataset.class);
        for (Dataset ds : wanted) {
            try {
                if (syncOne(ds)) {
                    fulls.add(ds);
                }
            } catch (Exception e) {
                log.error("{} sync failed", ds, e);
                failures.add(e);
            }
        }
        try {
            search.update(fulls);
        } catch (Exception e) {
            failures.add(e);
        }
        if (!failures.isEmpty()) {
            Exception first = failures.getFirst();
            failures.subList(1, failures.size()).forEach(first::addSuppressed);
            throw first;
        }
    }

    /** One dataset: its full dump if never imported, then the newer deltas. True if a full ran. */
    private boolean syncOne(Dataset ds) throws Exception {
        DilaClient dila = clients.get(ds);
        List<DilaArchive> available = dila.list().stream().filter(x -> x.dataset() == ds).toList();
        boolean fullImported = false;
        LocalDateTime last = lastDone(ds);
        if (jdbc.queryForObject(
                "SELECT count(*) FROM import_run WHERE kind = 'FULL' AND dataset = ? AND status = 'DONE'",
                Long.class, ds.name()) == 0) {
            DilaArchive full = available.stream().filter(x -> x.kind() == DilaArchive.Kind.FULL)
                    .reduce((x, y) -> y)
                    .orElseThrow(() -> new IllegalStateException("no " + ds + " full dump listed by DILA"));
            importer.importArchive(dila.download(full, dir));
            fullImported = true;
            last = lastDone(ds);
        }
        LocalDateTime since = last;
        List<DilaArchive> deltas = available.stream()
                .filter(x -> x.kind() == DilaArchive.Kind.DELTA && x.timestamp().isAfter(since)).toList();
        log.info("{}: {} new delta(s) since {}", ds, deltas.size(), since);
        for (DilaArchive d : deltas) {
            importer.importArchive(dila.download(d, dir));
        }
        return fullImported;
    }

    /**
     * Fresh full re-import (e.g. after an importer fix that changes the stored data): reset the
     * dataset's chronology so no archive is skipped, apply the plan, rebuild its search indices.
     * The FULL flow empties and refills the tables in one transaction, so the API keeps serving the
     * old data until it commits; each delta commits in turn. The archives must already be in
     * LEGI_DILA_DIR (a previous {@code sync} downloaded them).
     */
    private void reimport(Set<Dataset> wanted) throws Exception {
        Set<Dataset> fulls = EnumSet.noneOf(Dataset.class);
        for (Dataset ds : wanted) {
            Plan plan = plan(dir, ds);
            int reset = jdbc.update(
                    "UPDATE import_run SET status = 'FAILED', error = 'reset by reimport' "
                            + "WHERE status = 'DONE' AND dataset = ?", ds.name());
            log.info("{} reimport: {} archive(s) reset; applying {} then {} delta(s)", ds, reset,
                    plan.full().fileName(), plan.deltas().size());
            importer.importArchive(dir.resolve(plan.full().fileName()));
            for (DilaArchive d : plan.deltas()) {
                importer.importArchive(dir.resolve(d.fileName()));
            }
            fulls.add(ds);
        }
        search.update(fulls);
    }

    /** The reimport plan of a dataset's directory: its latest full dump, then every delta newer than it. */
    record Plan(DilaArchive full, List<DilaArchive> deltas) {
    }

    static Plan plan(Path dir, Dataset ds) throws java.io.IOException {
        DilaArchive full = null;
        List<DilaArchive> deltas = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.toList()) {
                Optional<DilaArchive> parsed = DilaArchive.parse(p.getFileName().toString());
                if (parsed.isEmpty() || parsed.get().dataset() != ds) {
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
            throw new IllegalStateException("no " + ds + " full dump (Freemium_*) in " + dir
                    + " — download it first (or run sync on a fresh database)");
        }
        DilaArchive f = full;
        List<DilaArchive> newer = deltas.stream().filter(d -> d.timestamp().isAfter(f.timestamp()))
                .sorted().toList();
        return new Plan(f, newer);
    }

    private LocalDateTime lastDone(Dataset ds) {
        Timestamp ts = jdbc.queryForObject(
                "SELECT max(archive_ts) FROM import_run WHERE status = 'DONE' AND dataset = ?",
                Timestamp.class, ds.name());
        return ts == null ? LocalDateTime.MIN : ts.toLocalDateTime();
    }
}
