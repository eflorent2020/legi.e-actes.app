package fr.alex_app.mcp.mcp.bodacc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import fr.alex_app.mcp.bodacc.Annonce;
import fr.alex_app.mcp.bodacc.Curseur;
import fr.alex_app.mcp.bodacc.Masquage;
import fr.alex_app.mcp.bodacc.Odsql;
import fr.alex_app.mcp.mcp.Params;
import fr.alex_app.mcp.mcp.ToolError;
import tools.jackson.databind.ObjectMapper;

/**
 * Critères communs des recherches BODACC (bodacc_rechercher, bodacc_procedures_collectives) : valeurs
 * permises, clause where construite à partir des arguments contrôlés et échappés, fenêtre de l'API.
 */
public final class Criteres {

    public static final List<String> TYPES_AVIS = List.of("annonce", "rectificatif", "annulation");
    public static final List<String> BULLETINS = List.of("A", "B", "C");
    public static final List<String> TRIS = List.of("recent", "ancien");

    /** Plafond de l'API : offset + limit ≤ 10 000. */
    public static final int MAX_FENETRE = 10_000;

    /** Paramètre réservé au plugin alex-app.fr (bac à sable) : voir {@link Masquage}. */
    public static final String MASQUER = "masquer_personnes";

    private Criteres() {
    }

    /** Déclaration du paramètre {@link #MASQUER}. */
    public static Params.Param masquerParam() {
        return Params.Param.bool("Réservé au plugin alex-app.fr (bac à sable) : données des personnes physiques "
                + "masquées ou marquées ⟦P:…⟧, ⟦ID:…⟧. Ne pas utiliser.");
    }

    /** L'annonce telle que rendue à l'assistant : masquée si {@code masquer_personnes} est demandé. */
    public static Annonce rendue(Annonce a, Map<String, Object> args, ObjectMapper mapper) {
        return Params.bool(args, MASQUER, false) ? Masquage.masquer(a, mapper) : a;
    }

    /** Clause where de la recherche, d'après les critères (valeurs contrôlées et échappées). */
    public static String where(Map<String, Object> args) {
        List<String> w = new ArrayList<>();
        String texte = Params.str(args, "texte");
        if (texte != null) {
            w.add(Odsql.search(null, texte, Params.bool(args, "expression_exacte", false)));
        }
        List<String> familles = Params.list(args, "famille");
        if (familles != null) {
            w.add(Odsql.or(familles.stream().map(f -> "familleavis = " + Odsql.quote(f)).toList()));
        }
        eq(w, "typeavis", Params.str(args, "type_avis"));
        eq(w, "publicationavis", Params.str(args, "bulletin"));
        String siren = Params.str(args, "siren");
        eq(w, "registre", siren == null ? null : Odsql.siren(siren));
        String nom = Params.str(args, "nom");
        if (nom != null) {
            w.add(Odsql.or(List.of(Odsql.search("commercant", nom, false), Odsql.search("listepersonnes", nom, false))));
        }
        String dep = Params.str(args, "departement");
        eq(w, "numerodepartement", dep == null ? null : Odsql.departement(dep));
        String cp = Params.str(args, "code_postal");
        if (cp != null && !cp.matches("\\d{5}")) {
            throw new IllegalArgumentException("code_postal invalide : « " + cp + " » (5 chiffres attendus).");
        }
        eq(w, "cp", cp);
        like(w, "ville", Params.str(args, "ville"));
        like(w, "tribunal", Params.str(args, "tribunal"));
        dates(w, Params.str(args, "date_min"), Params.str(args, "date_max"));
        return Odsql.and(w);
    }

    private static void eq(List<String> w, String field, String value) {
        if (value != null) {
            w.add(field + " = " + Odsql.quote(value));
        }
    }

    private static void like(List<String> w, String field, String value) {
        if (value != null) {
            w.add(field + " like " + Odsql.quote(value));
        }
    }

    private static void dates(List<String> w, String min, String max) {
        if (min != null) {
            w.add("dateparution >= " + Odsql.date(min));
        }
        if (max != null) {
            w.add("dateparution <= " + Odsql.date(max));
        }
    }

    /** Erreur lisible quand la reprise dépasserait la fenêtre de l'API (offset + limit ≤ 10 000). */
    public static void fenetre(Curseur cur, int lot) {
        if (cur != null && cur.rang() + lot > MAX_FENETRE) {
            throw new ToolError("Plus de " + MAX_FENETRE + " annonces parues le même jour pour ces critères : "
                    + "resserrer la recherche (famille, nature, département, tribunal…).");
        }
    }
}
