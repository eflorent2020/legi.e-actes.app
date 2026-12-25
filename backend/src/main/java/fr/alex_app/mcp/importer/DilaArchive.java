package fr.alex_app.mcp.importer;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An archive of the DILA open data: a full dump (Freemium_legi_global_*, Freemium_capp_global_*,
 * Freemium_cass_global_*) or a daily delta (LEGI_*, CAPP_*, CASS_*), of the LEGI (codes and laws),
 * CAPP (courts of appeal) or CASS (Cour de cassation) dataset.
 */
public record DilaArchive(String fileName, Kind kind, LocalDateTime timestamp, Dataset dataset)
        implements Comparable<DilaArchive> {

    public enum Kind { FULL, DELTA }

    public enum Dataset { LEGI, CAPP, CASS }

    static final Pattern NAME = Pattern.compile("(Freemium_(legi|capp|cass)_global|(LEGI|CAPP|CASS))_(\\d{8}-\\d{6})\\.tar\\.gz");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    public static Optional<DilaArchive> parse(String fileName) {
        Matcher m = NAME.matcher(fileName);
        if (!m.matches()) {
            return Optional.empty();
        }
        boolean full = m.group(2) != null;
        Dataset dataset = Dataset.valueOf((full ? m.group(2) : m.group(3)).toUpperCase(java.util.Locale.ROOT));
        return Optional.of(new DilaArchive(fileName, full ? Kind.FULL : Kind.DELTA,
                LocalDateTime.parse(m.group(4), TS), dataset));
    }

    @Override
    public int compareTo(DilaArchive o) {
        return timestamp.compareTo(o.timestamp);
    }
}
