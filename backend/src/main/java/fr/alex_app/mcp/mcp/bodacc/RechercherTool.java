package fr.alex_app.mcp.mcp.bodacc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.alex_app.mcp.bodacc.Annonce;
import fr.alex_app.mcp.bodacc.AnnonceFormat;
import fr.alex_app.mcp.bodacc.BodaccClient;
import fr.alex_app.mcp.bodacc.Curseur;
import fr.alex_app.mcp.bodacc.Historique;
import fr.alex_app.mcp.bodacc.Odsql;
import fr.alex_app.mcp.mcp.Params;
import fr.alex_app.mcp.mcp.Tool;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * bodacc_rechercher : recherche multicritère dans les annonces du BODACC, paginée par curseur
 * (date de parution : rang).
 */
public final class RechercherTool {

    private final ObjectMapper mapper;
    private final BodaccClient client;

    public RechercherTool(ObjectMapper mapper, BodaccClient client) {
        this.mapper = mapper;
        this.client = client;
    }

    public Tool tool() {
        Params params = new Params(mapper)
                .add("texte", Params.Param.string("Mots cherchés dans toute l'annonce (plein texte, approché)."))
                .add("expression_exacte", Params.Param.bool("texte cherché comme expression exacte (défaut false)."))
                .add("famille", Params.Param.strings("Familles d'avis : " + String.join(", ",
                        Historique.FAMILLES.entrySet().stream().map(e -> e.getKey() + " (" + e.getValue() + ")").toList())
                        + ".").oneOf(List.copyOf(Historique.FAMILLES.keySet())))
                .add("type_avis", Params.Param.string("annonce (avis initial), rectificatif, annulation.").oneOf(Criteres.TYPES_AVIS))
                .add("bulletin", Params.Param.string("A : ventes, créations, procédures ; B : modifications, "
                        + "radiations ; C : dépôts des comptes.").oneOf(Criteres.BULLETINS))
                .add("siren", Params.Param.string("SIREN (9 chiffres, espaces permis) ou SIRET."))
                .add("nom", Params.Param.string("Dénomination ou nom de la personne (transmis à l'API de la DILA)."))
                .add("departement", Params.Param.string("Département (ex. 84, 2A, 974)."))
                .add("code_postal", Params.Param.string("Code postal (5 chiffres)."))
                .add("ville", Params.Param.string("Ville."))
                .add("tribunal", Params.Param.string("Partie du nom du greffe (ex. « Avignon »)."))
                .add("date_min", Params.Param.string("Parue depuis cette date.").date(true))
                .add("date_max", Params.Param.string("Parue jusqu'à cette date.").date(true))
                .add("tri", Params.Param.string("recent (défaut) : les plus récentes d'abord ; ancien.").oneOf(Criteres.TRIS))
                .add("limite", Params.Param.integer("Annonces rendues (défaut 10).").between(1, 50))
                .add(Criteres.MASQUER, Criteres.masquerParam())
                .add("curseur", Params.Param.string("Pour la page suivante : valeur « curseur » indiquée à la fin "
                        + "de la réponse précédente (mêmes critères)."));
        return new Tool("bodacc_rechercher", "BODACC : rechercher des annonces",
                "Recherche multicritère dans les 52 millions d'annonces du BODACC (ventes et cessions, "
                        + "immatriculations, créations, procédures collectives, modifications, radiations, dépôts "
                        + "des comptes…) : texte, famille, SIREN, nom, lieu, tribunal, période. Rend pour chaque "
                        + "annonce la date, la famille, la personne, le SIREN, un résumé et l'identifiant (texte "
                        + "complet : bodacc_annonce ; tout l'historique d'une entreprise : bodacc_entreprise).",
                params, this::rechercher);
    }

    String rechercher(Map<String, Object> args) {
        boolean recentes = !"ancien".equals(Params.str(args, "tri"));
        int limite = Params.clampInt(args.get("limite"), 1, 50, 10);
        String raw = Params.str(args, "curseur");
        Curseur curseur = raw == null ? null : Curseur.parse(raw);
        Criteres.fenetre(curseur, limite);
        String dir = recentes ? "desc" : "asc";
        Map<String, String> q = new LinkedHashMap<>();
        q.put("where", Odsql.and(List.of(Criteres.where(args), curseur == null ? "" : curseur.clause(recentes))));
        q.put("order_by", "dateparution " + dir + ", id " + dir);
        q.put("limit", String.valueOf(limite));
        q.put("offset", curseur == null ? "0" : String.valueOf(curseur.rang()));
        JsonNode res = client.records(q);
        List<Annonce> page = new ArrayList<>();
        res.path("results").forEach(r -> page.add(Criteres.rendue(new Annonce(r, mapper), args, mapper)));
        return listeRecherche(page, res.path("total_count").asInt(), curseur, limite);
    }

    /** Page de résultats : total, annonces, curseur de la suite s'il en reste. */
    static String listeRecherche(List<Annonce> page, int total, Curseur curseur, int limite) {
        if (page.isEmpty()) {
            return curseur == null ? "Aucune annonce BODACC ne correspond à ces critères."
                    : "Aucune annonce de plus : la liste est terminée.";
        }
        StringBuilder out = new StringBuilder();
        out.append(total).append(curseur == null ? " annonce(s) au BODACC pour ces critères ; les " + page.size() + " premières :"
                : " annonce(s) à partir du curseur " + curseur + " ; les " + page.size() + " suivantes :").append('\n');
        for (int i = 0; i < page.size(); i++) {
            out.append('\n').append(i + 1).append(". ").append(AnnonceFormat.carte(page.get(i))).append('\n');
        }
        if (page.size() == limite && total > page.size()) {
            Curseur next = Curseur.suivant(curseur, page.stream().map(a -> a.text("dateparution")).toList());
            out.append("\n[Suite : rappeler l'outil avec les mêmes critères et curseur=").append(next).append(".]");
        }
        return out.toString().stripTrailing();
    }
}
