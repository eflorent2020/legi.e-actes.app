package app.eactes.legi.importer;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A LEGI archive of the DILA open data: the full dump (Freemium_legi_global_*) or a daily delta (LEGI_*). */
public record DilaArchive(String fileName, Kind kind, LocalDateTime timestamp) implements Comparable<DilaArchive> {

    public enum Kind { FULL, DELTA }

    static final Pattern NAME = Pattern.compile("(Freemium_legi_global|LEGI)_(\\d{8}-\\d{6})\\.tar\\.gz");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    public static Optional<DilaArchive> parse(String fileName) {
        Matcher m = NAME.matcher(fileName);
        if (!m.matches()) {
            return Optional.empty();
        }
        Kind kind = m.group(1).equals("LEGI") ? Kind.DELTA : Kind.FULL;
        return Optional.of(new DilaArchive(fileName, kind, LocalDateTime.parse(m.group(2), TS)));
    }

    @Override
    public int compareTo(DilaArchive o) {
        return timestamp.compareTo(o.timestamp);
    }
}
