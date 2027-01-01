package fr.alex_app.mcp.mcp.bodacc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.alex_app.mcp.bodacc.Annonce;
import fr.alex_app.mcp.bodacc.AnnonceFormat;
import fr.alex_app.mcp.bodacc.BodaccClient;
import fr.alex_app.mcp.bodacc.Curseur;
import fr.alex_app.mcp.bodacc.Odsql;
import fr.alex_app.mcp.bodacc.Procedures;
import fr.alex_app.mcp.mcp.Params;
import fr.alex_app.mcp.mcp.Tool;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * bodacc_procedures_collectives : annonces des procédures collectives par nature de jugement normalisée
 * ({@link Procedures}), pages remplies par lots après vérification locale.
 */
public final class ProceduresTool {

    /** Lignes lues par appel, et appels au plus par réponse, pour remplir une page après vérification locale. */
    static final int LOT = 100;
    static final int MAX_LOTS = 4;

    private final ObjectMapper mapper;
    private final BodaccClient client;

    public ProceduresTool(ObjectMapper mapper, BodaccClient client) {
        this.mapper = mapper;
        this.client = client;
    }

    public Tool tool() {
        StringBuilder natures = new StringBuilder();
        for (Procedures.Nature n : Procedures.Nature.values()) {
            natures.append(natures.isEmpty() ? "" : " ; ").append(n.code).append(" : ").append(n.libelle);
        }
        Params params = new Params(mapper)
                .add("nature", Params.Param.strings("Natures de jugement (défaut : toutes). " + natures + ".")
                        .oneOf(Procedures.Nature.codes()))
                .add("siren", Params.Param.string("SIREN (9 chiffres, espaces permis) ou SIRET."))
                .add("departement", Params.Param.string("Département (ex. 84, 2A, 974)."))
                .add("tribunal", Params.Param.string("Partie du nom du greffe (ex. « Avignon »)."))
                .add("date_min", Params.Param.string("Parue depuis cette date.").date(true))
                .add("date_max", Params.Param.string("Parue jusqu'à cette date.").date(true))
                .add("tri", Params.Param.string("recent (défaut) ; ancien.").oneOf(Criteres.TRIS))
                .add("limite", Params.Param.integer("Annonces rendues (défaut 10).").between(1, 50))
                .add(Criteres.MASQUER, Criteres.masquerParam())
                .add("curseur", Params.Param.string("Pour la page suivante : valeur « curseur » indiquée à la fin "
                        + "de la réponse précédente (mêmes critères)."));
        return new Tool("bodacc_procedures_collectives", "BODACC : procédures collectives par nature de jugement",
                "Annonces BODACC des procédures collectives (sauvegarde, redressement, liquidation judiciaires), de "
                        + "conciliation et de rétablissement professionnel, filtrées par nature de jugement "
                        + "normalisée (ouverture, conversion, plan, clôture, sanction, état des créances…), lieu, "
                        + "tribunal, SIREN et période. La nature est reconnue au libellé DILA et au texte du "
                        + "jugement (les tribunaux judiciaires publient souvent « Autre jugement et ordonnance »). "
                        + "Rend la nature, la personne, le SIREN, le résumé du jugement et l'identifiant.",
                params, this::procedures);
    }

    /** Une annonce retenue et sa nature normalisée. */
    record Jugee(Annonce annonce, Procedures.Nature nature) {
    }

    String procedures(Map<String, Object> args) {
        List<String> codes = Params.list(args, "nature");
        List<Procedures.Nature> natures = codes == null ? List.of() : codes.stream().map(Procedures.Nature::of).toList();
        boolean recentes = !"ancien".equals(Params.str(args, "tri"));
        int limite = Params.clampInt(args.get("limite"), 1, 50, 10);
        String raw = Params.str(args, "curseur");
        Curseur depart = raw == null ? null : Curseur.parse(raw);
        String where = Odsql.and(List.of(Procedures.clause(natures), Criteres.where(args)));
        Lecture l = new Lecture(depart, natures, limite, args);
        for (int lot = 0; lot < MAX_LOTS && !l.complete(); lot++) {
            l.lire(client.records(lotQuery(where, l.cur, recentes)));
        }
        return listeProcedures(l.retenues, l.total, depart, l.fini ? null : l.cur);
    }

    /** Requête d'un lot de {@link #LOT} annonces à partir du curseur. */
    private static Map<String, String> lotQuery(String where, Curseur cur, boolean recentes) {
        Criteres.fenetre(cur, LOT);
        String dir = recentes ? "desc" : "asc";
        Map<String, String> q = new LinkedHashMap<>();
        q.put("where", Odsql.and(List.of(where, cur == null ? "" : cur.clause(recentes))));
        q.put("order_by", "dateparution " + dir + ", id " + dir);
        q.put("limit", String.valueOf(LOT));
        q.put("offset", cur == null ? "0" : String.valueOf(cur.rang()));
        return q;
    }

    /**
     * Lecture par lots : les annonces sont classées ici et seules celles des natures demandées sont retenues ;
     * le curseur avance sur les annonces lues (retenues ou non), pas au-delà de la dernière retenue.
     */
    private final class Lecture {

        final List<Jugee> retenues = new ArrayList<>();
        final List<Procedures.Nature> natures;
        final int limite;
        final Map<String, Object> args;
        Curseur cur;
        boolean fini;
        int total = -1;

        Lecture(Curseur depart, List<Procedures.Nature> natures, int limite, Map<String, Object> args) {
            this.args = args;
            this.cur = depart;
            this.natures = natures;
            this.limite = limite;
        }

        boolean complete() {
            return fini || retenues.size() >= limite;
        }

        void lire(JsonNode res) {
            total = total < 0 ? res.path("total_count").asInt() : total;
            JsonNode rows = res.path("results");
            List<String> lues = new ArrayList<>();
            for (JsonNode r : rows) {
                if (retenues.size() == limite) {
                    break;
                }
                Annonce a = new Annonce(r, mapper);
                lues.add(a.text("dateparution"));
                Procedures.Nature n = nature(a);
                if (natures.isEmpty() || natures.contains(n)) {
                    retenues.add(new Jugee(Criteres.rendue(a, args, mapper), n));
                }
            }
            fini = lues.size() == rows.size() && rows.size() < LOT;
            cur = lues.isEmpty() ? cur : Curseur.suivant(cur, lues);
        }
    }

    private static Procedures.Nature nature(Annonce a) {
        JsonNode j = a.bloc("jugement");
        return Procedures.classer(a.famille(), j.path("nature").asString(""), j.path("complementJugement").asString(""));
    }

    /** Page de résultats : volume côté DILA, annonces avec leur nature, curseur de la suite. */
    static String listeProcedures(List<Jugee> retenues, int total, Curseur depart, Curseur suite) {
        if (retenues.isEmpty() && suite == null) {
            return depart == null ? "Aucune annonce de procédure ne correspond à ces critères."
                    : "Aucune annonce de plus : la liste est terminée.";
        }
        StringBuilder out = new StringBuilder();
        out.append(total).append(" annonce(s) candidates côté DILA").append(depart == null ? "" : " à partir du curseur " + depart)
                .append(" ; ").append(retenues.size()).append(" retenue(s) ici après vérification de la nature :\n");
        for (int i = 0; i < retenues.size(); i++) {
            Jugee j = retenues.get(i);
            out.append('\n').append(i + 1).append(". [").append(j.nature().libelle).append("] ")
                    .append(AnnonceFormat.carte(j.annonce())).append('\n');
        }
        if (suite != null) {
            out.append("\n[Suite : rappeler l'outil avec les mêmes critères et curseur=").append(suite).append(".]");
        }
        return out.toString().stripTrailing();
    }
}
