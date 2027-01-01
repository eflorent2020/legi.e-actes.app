package fr.alex_app.mcp.mcp.bodacc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.alex_app.mcp.bodacc.Annonce;
import fr.alex_app.mcp.bodacc.AnnonceFormat;
import fr.alex_app.mcp.bodacc.BodaccClient;
import fr.alex_app.mcp.bodacc.Historique;
import fr.alex_app.mcp.bodacc.Odsql;
import fr.alex_app.mcp.mcp.Params;
import fr.alex_app.mcp.mcp.Tool;
import tools.jackson.databind.ObjectMapper;

/**
 * bodacc_entreprise : historique BODACC d'une entreprise par son SIREN (synthèse puis chronologie).
 */
public final class EntrepriseTool {

    private final ObjectMapper mapper;
    private final BodaccClient client;

    public EntrepriseTool(ObjectMapper mapper, BodaccClient client) {
        this.mapper = mapper;
        this.client = client;
    }

    public Tool tool() {
        Params params = new Params(mapper)
                .add("siren", Params.Param.string("SIREN (9 chiffres, espaces permis) ou SIRET. Sans SIREN : le "
                        + "trouver avec bodacc_rechercher (nom, ville).").required())
                .add("inclure_depots", Params.Param.bool("Lister aussi chaque dépôt des comptes dans la chronologie "
                        + "(défaut false : seul le dernier figure dans la synthèse)."))
                .add("limite", Params.Param.integer("Annonces de la chronologie rendues (défaut 30).").between(1, 100))
                .add(Criteres.MASQUER, Criteres.masquerParam())
                .add("debut", Params.Param.integer("Rang de la première annonce de la chronologie (défaut 0).")
                        .between(0, 100_000));
        return new Tool("bodacc_entreprise", "BODACC : historique d'une entreprise",
                "Toutes les annonces BODACC d'une entreprise par son SIREN : synthèse (dénomination, forme, "
                        + "adresse, immatriculation, dernier dépôt des comptes, procédures collectives ou de "
                        + "rétablissement avec le dernier jugement publié, radiation) puis chronologie, les plus "
                        + "récentes d'abord. Pour vérifier la santé d'un cocontractant, d'un débiteur ou d'un "
                        + "adversaire.",
                params, this::entreprise);
    }

    String entreprise(Map<String, Object> args) {
        String siren = Odsql.siren(Params.str(args, "siren"));
        Map<String, String> q = new LinkedHashMap<>();
        q.put("where", "registre = " + Odsql.quote(siren));
        q.put("order_by", "dateparution desc, id desc");
        List<Annonce> annonces = new ArrayList<>();
        client.export(q).forEach(r -> annonces.add(Criteres.rendue(new Annonce(r, mapper), args, mapper)));
        if (annonces.isEmpty()) {
            return "Aucune annonce BODACC pour le SIREN " + siren + " (ou SIREN inconnu). Vérifier le numéro, ou "
                    + "chercher par nom avec bodacc_rechercher.";
        }
        boolean depots = Params.bool(args, "inclure_depots", false);
        List<Annonce> chrono = annonces.stream().filter(a -> depots || !"dpc".equals(a.famille())).toList();
        int from = Math.min(Params.clampInt(args.get("debut"), 0, 100_000, 0), chrono.size());
        int to = Math.min(chrono.size(), from + Params.clampInt(args.get("limite"), 1, 100, 30));
        StringBuilder out = new StringBuilder(Historique.synthese(sirenLu(siren, annonces, args), annonces));
        out.append("\n\nChronologie, les plus récentes d'abord").append(depots || chrono.size() == annonces.size()
                ? "" : " (hors " + (annonces.size() - chrono.size()) + " dépôts des comptes : inclure_depots=true pour les voir)")
                .append(chrono.isEmpty() ? " : aucune autre annonce." : " — rangs " + (from + 1) + " à " + to + " sur " + chrono.size() + " :");
        for (int i = from; i < to; i++) {
            Annonce a = chrono.get(i);
            out.append("\n- ").append(AnnonceFormat.joinNonBlank(" · ", a.text("dateparution"), a.text("familleavis_lib"),
                    "annonce".equals(a.text("typeavis")) ? "" : a.text("typeavis_lib"), AnnonceFormat.resume(a), "id " + a.id()));
        }
        if (to < chrono.size()) {
            out.append("\n[Suite : rappeler l'outil avec debut=").append(to).append(".]");
        }
        return out.toString();
    }

    /** SIREN affiché : masqué quand l'entreprise est une personne physique et que le masquage est demandé. */
    private static String sirenLu(String siren, List<Annonce> annonces, Map<String, Object> args) {
        boolean masque = Params.bool(args, Criteres.MASQUER, false)
                && annonces.stream().anyMatch(a -> a.id().startsWith(fr.alex_app.mcp.bodacc.Masquage.ID));
        return masque ? "[SIREN masqué]" : siren.substring(0, 3) + " " + siren.substring(3, 6) + " " + siren.substring(6);
    }
}
