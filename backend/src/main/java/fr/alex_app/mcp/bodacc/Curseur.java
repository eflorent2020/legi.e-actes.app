package fr.alex_app.mcp.bodacc;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Curseur de pagination d'une recherche triée par date de parution : « AAAA-MM-JJ:n » = reprendre à cette
 * date, après ses n premières annonces. L'API refuse {@code offset + limit > 10 000} et ne sait pas comparer
 * les identifiants (texte) : la page suivante filtre donc {@code dateparution <= date} (ou {@code >=} en
 * ordre croissant) et saute les n annonces de cette date déjà rendues — l'offset reste petit quelle que soit
 * la profondeur. Pur, testé.
 */
public record Curseur(String date, int rang) {

    private static final Pattern FORMAT = Pattern.compile("(\\d{4}-\\d{2}-\\d{2}):(\\d{1,5})");

    /** Curseur reçu de l'assistant ; erreur lisible s'il n'a pas la forme rendue par l'outil. */
    public static Curseur parse(String raw) {
        Matcher m = FORMAT.matcher(raw.trim());
        if (!m.matches()) {
            throw new IllegalArgumentException("curseur invalide : « " + raw + " » (reprendre la valeur indiquée à "
                    + "la fin de la réponse précédente, ex. 2026-12-11:20).");
        }
        return new Curseur(m.group(1), Integer.parseInt(m.group(2)));
    }

    /** Clause de reprise : les annonces de cette date et des dates suivantes dans l'ordre du tri. */
    public String clause(boolean recentesDabord) {
        return "dateparution " + (recentesDabord ? "<=" : ">=") + " " + Odsql.date(date);
    }

    /**
     * Curseur de la page suivante, d'après les dates de parution de la page rendue (non vide) et le curseur
     * qui l'a produite (null pour la première page).
     */
    public static Curseur suivant(Curseur courant, List<String> datesDeLaPage) {
        String last = datesDeLaPage.get(datesDeLaPage.size() - 1);
        int n = (int) datesDeLaPage.stream().filter(last::equals).count();
        boolean memeDate = courant != null && courant.date.equals(last) && n == datesDeLaPage.size();
        return new Curseur(last, memeDate ? courant.rang + n : n);
    }

    @Override
    public String toString() {
        return date + ":" + rang;
    }
}
