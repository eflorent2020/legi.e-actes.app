package fr.alex_app.mcp.bodacc;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fragments ODSQL (langage de requête OpenDataSoft) construits à partir de valeurs contrôlées : jamais de
 * texte de l'assistant concaténé brut dans une clause. Chaînes entre guillemets avec {@code "} et
 * {@code \} échappés, dates et codes validés. Pures, testées.
 */
public final class Odsql {

    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern DEPARTEMENT = Pattern.compile("(?i)\\d{2,3}|2[AB]");
    /** Identifiant d'annonce : bulletin (A, B, C), numéro de parution (8 chiffres), numéro d'annonce. */
    private static final Pattern ANNONCE_ID = Pattern.compile("(?i)[ABC]\\d{9,14}");
    private static final Pattern ANNONCE_ID_IN_URL = Pattern.compile("(?i)\\bid[:=]([ABC]\\d{9,14})\\b");

    private Odsql() {
    }

    /** Littéral chaîne ODSQL : {@code "…"}, guillemets et barres obliques inverses échappés. */
    public static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Littéral date ODSQL {@code date'AAAA-MM-JJ'} ; erreur lisible si le format n'est pas respecté. */
    public static String date(String iso) {
        if (iso == null || !ISO_DATE.matcher(iso).matches()) {
            throw new IllegalArgumentException("Date invalide : « " + iso + " » (format AAAA-MM-JJ attendu).");
        }
        return "date'" + iso + "'";
    }

    /** Numéro de département normalisé (« 6 » → « 06 », « 2a » → « 2A ») ; erreur lisible sinon. */
    public static String departement(String raw) {
        String d = raw.trim().toUpperCase(Locale.ROOT);
        if (d.length() == 1 && Character.isDigit(d.charAt(0))) {
            d = "0" + d;
        }
        if (!DEPARTEMENT.matcher(d).matches()) {
            throw new IllegalArgumentException("departement invalide : « " + raw
                    + " » (numéro attendu : 75, 2A, 974…).");
        }
        return d;
    }

    /**
     * Identifiant d'annonce à partir de l'identifiant lui-même (« A202602384036 ») ou de l'URL bodacc.fr
     * qui le porte ({@code …?q.id=id:A202602384036}) ; erreur lisible sinon.
     */
    public static String annonceId(String raw) {
        String s = raw.trim();
        if (ANNONCE_ID.matcher(s).matches()) {
            return s.toUpperCase(Locale.ROOT);
        }
        Matcher m = ANNONCE_ID_IN_URL.matcher(s);
        if (m.find()) {
            return m.group(1).toUpperCase(Locale.ROOT);
        }
        throw new IllegalArgumentException("id invalide : « " + raw + " » (identifiant d'annonce attendu, "
                + "ex. A202602384036, ou l'URL bodacc.fr de l'annonce).");
    }

    /** Conjonction des clauses non vides, chacune entre parenthèses ; "" s'il n'y en a aucune. */
    public static String and(List<String> clauses) {
        return join(clauses, " and ");
    }

    /** Disjonction des clauses non vides, chacune entre parenthèses ; "" s'il n'y en a aucune. */
    public static String or(List<String> clauses) {
        return join(clauses, " or ");
    }

    private static String join(List<String> clauses, String op) {
        List<String> kept = clauses.stream().filter(c -> c != null && !c.isBlank()).toList();
        if (kept.size() == 1) {
            return kept.get(0);
        }
        return String.join(op, kept.stream().map(c -> "(" + c + ")").toList());
    }
}
