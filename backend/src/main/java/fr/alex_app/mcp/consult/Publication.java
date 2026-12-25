package fr.alex_app.mcp.consult;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Publication of a text in the Journal officiel, as the live API reports it. LEGI's DATE_PUBLI is sometimes a
 * few days late; ORIGINE_PUBLI ("JORF n°0303 du 31 décembre 2009") carries the real issue date, which the API
 * uses. When ORIGINE_PUBLI is empty the API writes "JORF du 07 janvier 1978" from DATE_PUBLI.
 */
final class Publication {

    private static final Locale FR = Locale.FRENCH;
    private static final Pattern ISSUE_DATE = Pattern.compile("du (\\d{1,2})(?:er)? (\\p{L}+) (\\d{4})");
    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("dd MMMM yyyy", FR);
    private static final String[] MONTHS = { "janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
            "septembre", "octobre", "novembre", "décembre" };

    private Publication() {
    }

    static LocalDate date(Map<String, Object> texte) {
        LocalDate fromOrigine = parse((String) texte.get("origine_publi"));
        return fromOrigine != null ? fromOrigine : ArticleView.date(texte.get("date_publi"));
    }

    static String origine(Map<String, Object> texte) {
        String o = (String) texte.get("origine_publi");
        if (o != null && !o.isBlank()) {
            return o;
        }
        LocalDate d = ArticleView.date(texte.get("date_publi"));
        return d == null || Piste.END.equals(d) ? "" : "JORF du " + LABEL.format(d);
    }

    static LocalDate parse(String origine) {
        if (origine == null) {
            return null;
        }
        return found(ISSUE_DATE.matcher(origine));
    }

    private static LocalDate found(Matcher m) {
        if (!m.find()) {
            return null;
        }
        for (int i = 0; i < MONTHS.length; i++) {
            if (MONTHS[i].equalsIgnoreCase(m.group(2))) {
                return LocalDate.of(Integer.parseInt(m.group(3)), i + 1, Integer.parseInt(m.group(1)));
            }
        }
        return null;
    }
}
