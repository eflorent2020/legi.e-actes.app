package app.eactes.legi.importer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Lists and downloads the LEGI archives of https://echanges.dila.gouv.fr/OPENDATA/LEGI/ (an Apache index). */
public class DilaClient {

    private static final Logger log = LoggerFactory.getLogger(DilaClient.class);

    private final URI base;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public DilaClient(String baseUrl) {
        this.base = URI.create(baseUrl.endsWith("/") ? baseUrl : baseUrl + "/");
    }

    /** Every archive of the index, oldest first. */
    public List<DilaArchive> list() throws IOException, InterruptedException {
        HttpResponse<String> res = http.send(get(base).build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            throw new IOException("GET " + base + " -> " + res.statusCode());
        }
        TreeSet<DilaArchive> found = new TreeSet<>();
        Matcher m = DilaArchive.NAME.matcher(res.body());
        while (m.find()) {
            DilaArchive.parse(m.group()).ifPresent(found::add);
        }
        return List.copyOf(found);
    }

    /** Downloads into dir (atomically: .part then rename); an existing file is reused. */
    public Path download(DilaArchive archive, Path dir) throws IOException, InterruptedException {
        Path target = dir.resolve(archive.fileName());
        if (Files.isRegularFile(target)) {
            return target;
        }
        Files.createDirectories(dir);
        Path part = dir.resolve(archive.fileName() + ".part");
        URI uri = base.resolve(archive.fileName());
        log.info("downloading {}", uri);
        HttpResponse<Path> res = http.send(get(uri).timeout(Duration.ofHours(2)).build(),
                HttpResponse.BodyHandlers.ofFile(part));
        if (res.statusCode() != 200) {
            Files.deleteIfExists(part);
            throw new IOException("GET " + uri + " -> " + res.statusCode());
        }
        return Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
    }

    private static HttpRequest.Builder get(URI uri) {
        return HttpRequest.newBuilder(uri).header("User-Agent", "legi.e-actes.app importer").GET();
    }
}
