package fr.alex_app.mcp.judilibre;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Les archives de rejeu (docs/JUDILIBRE-importer.md §5) : chaque lot reçu, une décision par ligne, en NDJSON
 * gzip, sous {@code <racine>/<run>-<kind>/<groupe>/<n>-<récupéré à, ms>.ndjson.gz}. Un rejeu relit le dernier
 * import complet puis les deltas suivants. {@code purge.txt} liste les ids supprimés : une passe réécrit les
 * fichiers qui les contiennent.
 */
public class NdjsonArchive {

    static final Pattern RUN_DIR = Pattern.compile("(\\d+)-(full|delta|check)");
    static final Pattern FILE = Pattern.compile("(\\d+)-(\\d+)\\.ndjson\\.gz");
    static final String PURGE = "purge.txt";

    /** Un fichier d'archive et l'heure de récupération de son lot. */
    public record Lot(Path file, Instant fetchedAt) {
    }

    private final Path root;
    private final ObjectMapper mapper;

    public NdjsonArchive(Path root, ObjectMapper mapper) {
        this.root = root;
        this.mapper = mapper;
    }

    public Path root() {
        return root;
    }

    /** Écrit un lot (écriture dans un fichier temporaire puis renommage : jamais de fichier tronqué). */
    public Path write(long runId, String kind, String group, int n, Instant fetchedAt, List<JsonNode> decisions) {
        Path dir = root.resolve(runId + "-" + kind).resolve(group);
        Path file = dir.resolve(n + "-" + fetchedAt.toEpochMilli() + ".ndjson.gz");
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(file.getFileName() + ".tmp");
            try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(
                    new GZIPOutputStream(Files.newOutputStream(tmp)), StandardCharsets.UTF_8))) {
                for (JsonNode d : decisions) {
                    w.write(mapper.writeValueAsString(d));
                    w.write('\n');
                }
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Ajoute un id supprimé à purge.txt. */
    public void markDeleted(String id) {
        try {
            Files.createDirectories(root);
            Files.writeString(root.resolve(PURGE), id + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Les lots à rejouer : ceux du passage complet {@code fullRun}, puis ceux des passages suivants, dans l'ordre. */
    public List<Lot> replayPlan(long fullRun) throws IOException {
        List<Lot> out = new ArrayList<>();
        for (Path runDir : runDirs()) {
            Matcher m = RUN_DIR.matcher(runDir.getFileName().toString());
            m.matches();
            long id = Long.parseLong(m.group(1));
            boolean full = "full".equals(m.group(2));
            if (id < fullRun || (full && id != fullRun)) {
                continue;
            }
            out.addAll(lots(runDir));
        }
        return out;
    }

    /** Lit les décisions d'un lot. */
    public void read(Lot lot, Consumer<JsonNode> each) throws IOException {
        try (BufferedReader r = reader(lot.file())) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.isBlank()) {
                    each.accept(mapper.readTree(line));
                }
            }
        }
    }

    /**
     * Rétention : supprime les archives des passages antérieurs au dernier import complet {@code keepFrom} et,
     * parmi les suivants, les deltas plus anciens que {@code deltaCutoff}.
     *
     * @return le nombre de répertoires de passage supprimés
     */
    public int retain(long keepFrom, Instant deltaCutoff) throws IOException {
        int removed = 0;
        for (Path runDir : runDirs()) {
            Matcher m = RUN_DIR.matcher(runDir.getFileName().toString());
            m.matches();
            long id = Long.parseLong(m.group(1));
            boolean old = id < keepFrom;
            boolean staleDelta = !"full".equals(m.group(2)) && Files.getLastModifiedTime(runDir).toInstant()
                    .isBefore(deltaCutoff);
            if (old || staleDelta) {
                deleteTree(runDir);
                removed++;
            }
        }
        return removed;
    }

    /**
     * Passe de purge : réécrit, sans les lignes concernées, chaque fichier d'archive qui contient un id de
     * purge.txt.
     *
     * @return le nombre de lignes retirées
     */
    public int purge() throws IOException {
        Path list = root.resolve(PURGE);
        if (!Files.exists(list)) {
            return 0;
        }
        Set<String> ids = new HashSet<>(Files.readAllLines(list, StandardCharsets.UTF_8));
        ids.remove("");
        if (ids.isEmpty()) {
            return 0;
        }
        int removed = 0;
        for (Path runDir : runDirs()) {
            for (Lot lot : lots(runDir)) {
                removed += rewriteWithout(lot.file(), ids);
            }
        }
        return removed;
    }

    private int rewriteWithout(Path file, Set<String> ids) throws IOException {
        List<String> kept = new ArrayList<>();
        int dropped = 0;
        try (BufferedReader r = reader(file)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                String id = mapper.readTree(line).path("id").asString("");
                if (ids.contains(id)) {
                    dropped++;
                } else {
                    kept.add(line);
                }
            }
        }
        if (dropped > 0) {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(
                    new GZIPOutputStream(Files.newOutputStream(tmp)), StandardCharsets.UTF_8))) {
                for (String l : kept) {
                    w.write(l);
                    w.write('\n');
                }
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        return dropped;
    }

    private List<Path> runDirs() throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(root)) {
            return s.filter(Files::isDirectory)
                    .filter(p -> RUN_DIR.matcher(p.getFileName().toString()).matches())
                    .sorted(Comparator.comparingLong(p -> Long.parseLong(p.getFileName().toString().split("-")[0])))
                    .toList();
        }
    }

    private List<Lot> lots(Path runDir) throws IOException {
        List<Lot> out = new ArrayList<>();
        try (Stream<Path> s = Files.walk(runDir)) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                Matcher m = FILE.matcher(p.getFileName().toString());
                if (m.matches()) {
                    out.add(new Lot(p, Instant.ofEpochMilli(Long.parseLong(m.group(2)))));
                }
            }
        }
        out.sort(Comparator.comparing(Lot::fetchedAt).thenComparing(l -> l.file().toString()));
        return out;
    }

    private static BufferedReader reader(Path file) throws IOException {
        return new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(file)),
                StandardCharsets.UTF_8));
    }

    private static void deleteTree(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }
}
