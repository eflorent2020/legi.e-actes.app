package fr.alex_app.mcp.mcp;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import fr.alex_app.mcp.bodacc.Annonce;
import fr.alex_app.mcp.bodacc.AnnonceFormat;
import fr.alex_app.mcp.bodacc.BodaccClient;
import fr.alex_app.mcp.bodacc.Curseur;
import fr.alex_app.mcp.bodacc.Historique;
import fr.alex_app.mcp.bodacc.Odsql;
import fr.alex_app.mcp.bodacc.Procedures;
import fr.alex_app.mcp.bodacc.RetablissementPersonnel;
import fr.alex_app.mcp.bodacc.RetablissementPersonnel.Categorie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Outils MCP BODACC (Bulletin officiel des annonces civiles et commerciales), servis en direct par l'API
 * ouverte de la DILA ({@link BodaccClient}) : recherche multicritère, annonce complète par son identifiant,
 * historique d'une entreprise par son SIREN, annonces de rétablissement personnel et de surendettement
 * classées. Conception : docs/BODACC-conception.md.
 *
 * Dans bodacc_retablissement_personnel, les filtres nominatifs (nom, tribunal) sont appliqués ici, après
 * réception : aucun nom de personne n'est envoyé à l'API de la DILA. bodacc_rechercher, elle, transmet le nom
 * cherché (recherche sur 52 millions d'annonces, impossible à filtrer ici).
 */
@Component
public class BodaccTools {

    /** Longueur maximale de l'extrait du jugement dans une liste. */
    static final int EXTRAIT = 300;

    static final String COUVERTURE = "Couverture : l'open data BODACC ne contient qu'une partie des décisions de "
            + "rétablissement personnel (surtout publiées par les greffes des tribunaux judiciaires) : l'absence "
            + "d'annonce ne prouve pas l'absence de procédure. Une annonce décrit la situation à sa date de parution.";

    /** Champs rapatriés pour une liste (l'export complet alourdirait la réponse sans servir). */
    private static final String CHAMPS_LISTE = "id,publicationavis,numeroannonce,dateparution,typeavis,typeavis_lib,"
            + "familleavis,familleavis_lib,numerodepartement,departement_nom_officiel,tribunal,commercant,ville,cp,"
            + "jugement,url_complete";

    private final ObjectMapper mapper;
    private final BodaccClient client;
    private final List<Tool> tools;

    public BodaccTools(ObjectMapper mapper, BodaccClient client) {
        this.mapper = mapper;
        this.client = client;
        this.tools = List.of(rechercherTool(), annonceTool(), entrepriseTool(), proceduresTool(), retablissementTool(),
                referentielTool());
    }

    public List<Tool> tools() {
        return tools;
    }

    // ------------------------------------------------------------------ bodacc_rechercher

    static final List<String> TYPES_AVIS = List.of("annonce", "rectificatif", "annulation");
    static final List<String> BULLETINS = List.of("A", "B", "C");
    static final List<String> TRIS = List.of("recent", "ancien");

    /** Plafond de l'API : offset + limit ≤ 10 000. */
    static final int MAX_FENETRE = 10_000;

    private Tool rechercherTool() {
        Params params = new Params(mapper)
                .add("texte", Params.Param.string("Mots cherchés dans toute l'annonce (plein texte, approché)."))
                .add("expression_exacte", Params.Param.bool("texte cherché comme expression exacte (défaut false)."))
                .add("famille", Params.Param.strings("Familles d'avis : " + String.join(", ",
                        Historique.FAMILLES.entrySet().stream().map(e -> e.getKey() + " (" + e.getValue() + ")").toList())
                        + ".").oneOf(List.copyOf(Historique.FAMILLES.keySet())))
                .add("type_avis", Params.Param.string("annonce (avis initial), rectificatif, annulation.").oneOf(TYPES_AVIS))
                .add("bulletin", Params.Param.string("A : ventes, créations, procédures ; B : modifications, "
                        + "radiations ; C : dépôts des comptes.").oneOf(BULLETINS))
                .add("siren", Params.Param.string("SIREN (9 chiffres, espaces permis) ou SIRET."))
                .add("nom", Params.Param.string("Dénomination ou nom de la personne (transmis à l'API de la DILA)."))
                .add("departement", Params.Param.string("Département (ex. 84, 2A, 974)."))
                .add("code_postal", Params.Param.string("Code postal (5 chiffres)."))
                .add("ville", Params.Param.string("Ville."))
                .add("tribunal", Params.Param.string("Partie du nom du greffe (ex. « Avignon »)."))
                .add("date_min", Params.Param.string("Parue depuis cette date.").date(true))
                .add("date_max", Params.Param.string("Parue jusqu'à cette date.").date(true))
                .add("tri", Params.Param.string("recent (défaut) : les plus récentes d'abord ; ancien.").oneOf(TRIS))
                .add("limite", Params.Param.integer("Annonces rendues (défaut 10).").between(1, 50))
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

    /** Clause where de la recherche, d'après les critères (valeurs contrôlées et échappées). */
    static String rechercheWhere(Map<String, Object> args) {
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

    String rechercher(Map<String, Object> args) {
        boolean recentes = !"ancien".equals(Params.str(args, "tri"));
        int limite = Params.clampInt(args.get("limite"), 1, 50, 10);
        String raw = Params.str(args, "curseur");
        Curseur curseur = raw == null ? null : Curseur.parse(raw);
        if (curseur != null && curseur.rang() + limite > MAX_FENETRE) {
            throw new ToolError("Plus de " + MAX_FENETRE + " annonces parues le même jour pour ces critères : "
                    + "resserrer la recherche (famille, département, texte…).");
        }
        String dir = recentes ? "desc" : "asc";
        Map<String, String> q = new LinkedHashMap<>();
        q.put("where", Odsql.and(List.of(rechercheWhere(args), curseur == null ? "" : curseur.clause(recentes))));
        q.put("order_by", "dateparution " + dir + ", id " + dir);
        q.put("limit", String.valueOf(limite));
        q.put("offset", curseur == null ? "0" : String.valueOf(curseur.rang()));
        JsonNode res = client.records(q);
        List<Annonce> page = new ArrayList<>();
        res.path("results").forEach(r -> page.add(new Annonce(r, mapper)));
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

    // ------------------------------------------------------------------ bodacc_entreprise

    private Tool entrepriseTool() {
        Params params = new Params(mapper)
                .add("siren", Params.Param.string("SIREN (9 chiffres, espaces permis) ou SIRET. Sans SIREN : le "
                        + "trouver avec bodacc_rechercher (nom, ville).").required())
                .add("inclure_depots", Params.Param.bool("Lister aussi chaque dépôt des comptes dans la chronologie "
                        + "(défaut false : seul le dernier figure dans la synthèse)."))
                .add("limite", Params.Param.integer("Annonces de la chronologie rendues (défaut 30).").between(1, 100))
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
        client.export(q).forEach(r -> annonces.add(new Annonce(r, mapper)));
        if (annonces.isEmpty()) {
            return "Aucune annonce BODACC pour le SIREN " + siren + " (ou SIREN inconnu). Vérifier le numéro, ou "
                    + "chercher par nom avec bodacc_rechercher.";
        }
        boolean depots = Params.bool(args, "inclure_depots", false);
        List<Annonce> chrono = annonces.stream().filter(a -> depots || !"dpc".equals(a.famille())).toList();
        int from = Math.min(Params.clampInt(args.get("debut"), 0, 100_000, 0), chrono.size());
        int to = Math.min(chrono.size(), from + Params.clampInt(args.get("limite"), 1, 100, 30));
        StringBuilder out = new StringBuilder(Historique.synthese(siren, annonces));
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

    // ------------------------------------------------------------------ bodacc_procedures_collectives

    /** Lignes lues par appel, et appels au plus par réponse, pour remplir une page après vérification locale. */
    static final int LOT = 100;
    static final int MAX_LOTS = 4;

    private Tool proceduresTool() {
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
                .add("tri", Params.Param.string("recent (défaut) ; ancien.").oneOf(TRIS))
                .add("limite", Params.Param.integer("Annonces rendues (défaut 10).").between(1, 50))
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
        String where = Odsql.and(List.of(Procedures.clause(natures), rechercheWhere(args)));
        Lecture l = new Lecture(depart, natures, limite);
        for (int lot = 0; lot < MAX_LOTS && !l.complete(); lot++) {
            l.lire(client.records(lotQuery(where, l.cur, recentes)));
        }
        return listeProcedures(l.retenues, l.total, depart, l.fini ? null : l.cur);
    }

    /** Requête d'un lot de {@link #LOT} annonces à partir du curseur. */
    private static Map<String, String> lotQuery(String where, Curseur cur, boolean recentes) {
        if (cur != null && cur.rang() + LOT > MAX_FENETRE) {
            throw new ToolError("Plus de " + MAX_FENETRE + " annonces parues le même jour pour ces critères : "
                    + "resserrer la recherche (nature, département, tribunal…).");
        }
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
        Curseur cur;
        boolean fini;
        int total = -1;

        Lecture(Curseur depart, List<Procedures.Nature> natures, int limite) {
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
                    retenues.add(new Jugee(a, n));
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

    // ------------------------------------------------------------------ bodacc_referentiel

    static final List<String> REFERENTIELS = List.of("familles", "types_avis", "bulletins", "natures_procedures",
            "categories_rp", "glossaire");

    private Tool referentielTool() {
        Params params = new Params(mapper)
                .add("quoi", Params.Param.string("familles, types_avis, bulletins, natures_procedures (filtre nature "
                        + "de bodacc_procedures_collectives), categories_rp (filtre categorie de "
                        + "bodacc_retablissement_personnel), glossaire (définitions officielles du BODACC).")
                        .oneOf(REFERENTIELS).required())
                .add("terme", Params.Param.string("glossaire : terme ou mot cherché (ex. « conciliation »)."));
        return new Tool("bodacc_referentiel", "BODACC : valeurs des filtres et glossaire",
                "Valeurs possibles des filtres des outils bodacc_* (familles d'avis, types d'avis, bulletins, "
                        + "natures de jugement, catégories de rétablissement personnel) et glossaire officiel du "
                        + "BODACC (définitions de la DILA : liquidation judiciaire, conciliation, dépôt des comptes…).",
                params, this::referentiel);
    }

    String referentiel(Map<String, Object> args) {
        String quoi = Params.str(args, "quoi");
        return switch (quoi) {
            case "familles" -> "Familles d'avis (filtre famille) :\n" + String.join("\n",
                    Historique.FAMILLES.entrySet().stream().map(e -> "- " + e.getKey() + " : " + e.getValue()).toList());
            case "types_avis" -> "Types d'avis (filtre type_avis) :\n- annonce : avis initial\n- rectificatif : avis "
                    + "rectificatif (corrige un avis précédent)\n- annulation : avis d'annulation";
            case "bulletins" -> "Bulletins (filtre bulletin) :\n- A : ventes et cessions, immatriculations, créations, "
                    + "procédures collectives, conciliation, rétablissement\n- B : modifications diverses, radiations\n"
                    + "- C : dépôts des comptes";
            case "natures_procedures" -> "Natures de jugement (filtre nature de bodacc_procedures_collectives) :\n"
                    + String.join("\n", List.of(Procedures.Nature.values()).stream()
                            .map(n -> "- " + n.code + " : " + n.libelle).toList());
            case "categories_rp" -> "Catégories (filtre categorie de bodacc_retablissement_personnel) :\n"
                    + String.join("\n", List.of(Categorie.values()).stream().map(c -> "- " + c.code + " : " + c.libelle).toList());
            default -> glossaire(Params.str(args, "terme"));
        };
    }

    private String glossaire(String terme) {
        List<JsonNode> entrees = new ArrayList<>();
        client.exportDataset("glossaire", Map.of("order_by", "terme")).forEach(entrees::add);
        String cherche = terme == null ? null : RetablissementPersonnel.normalize(terme);
        List<JsonNode> retenues = entrees.stream().filter(e -> cherche == null
                || RetablissementPersonnel.normalize(e.path("terme").asString("")).contains(cherche)).toList();
        if (retenues.isEmpty() && cherche != null) {
            retenues = entrees.stream().filter(e -> RetablissementPersonnel.normalize(e.path("definition").asString(""))
                    .contains(cherche)).toList();
        }
        if (retenues.isEmpty()) {
            return "Aucun terme du glossaire BODACC ne correspond à « " + terme + " ».";
        }
        if (cherche == null) {
            return "Glossaire BODACC (" + retenues.size() + " termes ; préciser terme pour les définitions) :\n"
                    + String.join(" · ", retenues.stream().map(e -> e.path("terme").asString("")).toList());
        }
        StringBuilder out = new StringBuilder("Glossaire BODACC (DILA) :");
        for (JsonNode e : retenues) {
            out.append("\n\n").append(e.path("terme").asString("")).append(" : ").append(e.path("definition").asString("").strip());
            String lien = e.path("lien").asString("");
            if (!lien.isEmpty()) {
                out.append("\n  Voir : ").append(AnnonceFormat.joinNonBlank(" — ", e.path("titre_lien").asString(""), lien));
            }
        }
        return out.toString();
    }

    // ------------------------------------------------------------------ bodacc_annonce

    private Tool annonceTool() {
        Params params = new Params(mapper)
                .add("id", Params.Param.string("Identifiant de l'annonce (ex. A202602384036 : bulletin, n° de "
                        + "parution, n° d'annonce), ou son URL bodacc.fr.").required())
                .add("debut", Params.Param.integer("Pour lire la suite d'une annonce longue : position (en "
                        + "caractères) indiquée à la fin de la réponse précédente.").between(0, 10_000_000));
        return new Tool("bodacc_annonce", "BODACC : une annonce complète",
                "Texte complet d'une annonce du BODACC (A : ventes, créations, procédures collectives, "
                        + "rétablissement personnel… ; B : modifications, radiations ; C : dépôts des comptes) "
                        + "par son identifiant : personnes, établissements, jugement, acte, avis précédent, lien "
                        + "bodacc.fr. L'identifiant figure dans les résultats des autres outils bodacc_*.",
                params, this::annonce);
    }

    String annonce(Map<String, Object> args) {
        String id = Odsql.annonceId(Params.str(args, "id"));
        Map<String, String> q = new LinkedHashMap<>();
        q.put("where", "id = " + Odsql.quote(id));
        q.put("limit", "1");
        JsonNode results = client.records(q).path("results");
        if (results.isEmpty()) {
            throw new ToolError("Annonce BODACC introuvable : " + id + ". Vérifier l'identifiant (bulletin A, B "
                    + "ou C suivi du numéro de parution et du numéro d'annonce).");
        }
        String text = AnnonceFormat.complete(new Annonce(results.get(0), mapper));
        return Texts.chunk(text, Params.clampInt(args.get("debut"), 0, Integer.MAX_VALUE, 0));
    }

    // ------------------------------------------------------------------ bodacc_retablissement_personnel

    private Tool retablissementTool() {
        Params params = new Params(mapper)
                .add("categorie", Params.Param.strings("Catégories retenues (défaut : toutes sauf "
                        + "retablissement_professionnel). rp_sans_lj : rétablissement personnel sans liquidation ; "
                        + "rp_avec_lj_ouverture ; rp_avec_lj_cloture (insuffisance d'actif, extinction du passif) ; "
                        + "autre_rp ; surendettement : renvoi à la commission, patrimoine personnel de l'EI ; "
                        + "retablissement_professionnel : procédure du Code de commerce (L.645-1 s.).")
                        .oneOf(Categorie.codes()))
                .add("departement", Params.Param.string("Département du tribunal (ex. 84, 2A, 974)."))
                .add("tribunal", Params.Param.string("Partie du nom du greffe (ex. « Avignon »)."))
                .add("nom", Params.Param.string("Partie du nom du débiteur (filtré par ce serveur : le nom "
                        + "n'est pas transmis à l'API de la DILA)."))
                .add("date_min", Params.Param.string("Parue au BODACC depuis cette date.").date(true))
                .add("date_max", Params.Param.string("Parue au BODACC jusqu'à cette date.").date(true))
                .add("inclure_professionnel", Params.Param.bool("Inclure le rétablissement professionnel "
                        + "(≈ 1 700 annonces ; défaut false)."))
                .add("limite", Params.Param.integer("Nombre d'annonces rendues (défaut 20).").between(1, 50))
                .add("debut", Params.Param.integer("Rang de la première annonce rendue (défaut 0), pour la "
                        + "suite d'une liste.").between(0, 100_000));
        return new Tool("bodacc_retablissement_personnel", "BODACC : rétablissement personnel et surendettement",
                "Annonces du BODACC relatives au rétablissement personnel (surendettement des particuliers : "
                        + "sans liquidation judiciaire, avec liquidation — ouverture, clôture) et au surendettement "
                        + "du patrimoine personnel des entrepreneurs individuels ; en option, le rétablissement "
                        + "professionnel. Le BODACC ne les range pas à part : elles sont reconnues au texte du "
                        + "jugement puis classées. Les plus récentes d'abord, avec date du jugement, n° RG, "
                        + "tribunal, débiteur et identifiant (texte complet : bodacc_annonce).",
                params, this::retablissement);
    }

    /** Filtres de l'outil, lus des arguments. */
    record RpFiltre(List<Categorie> categories, String departement, String tribunal, String nom, String dateMin,
            String dateMax, boolean professionnel, int limite, int debut) {

        static RpFiltre from(Map<String, Object> args) {
            List<String> codes = Params.list(args, "categorie");
            List<Categorie> cats = codes == null ? null : codes.stream().map(Categorie::of).toList();
            boolean pro = Params.bool(args, "inclure_professionnel", false)
                    || (cats != null && cats.contains(Categorie.RETABLISSEMENT_PROFESSIONNEL));
            if (cats == null) {
                cats = List.of(Categorie.values()).stream()
                        .filter(c -> pro || c != Categorie.RETABLISSEMENT_PROFESSIONNEL).toList();
            }
            String dep = Params.str(args, "departement");
            return new RpFiltre(cats, dep == null ? null : Odsql.departement(dep), Params.str(args, "tribunal"),
                    Params.str(args, "nom"), Params.str(args, "date_min"), Params.str(args, "date_max"), pro,
                    Params.clampInt(args.get("limite"), 1, 50, 20), Params.clampInt(args.get("debut"), 0, 100_000, 0));
        }

        /** Requête d'export : sources, période et département côté DILA ; le reste est filtré ici. */
        Map<String, String> query() {
            List<String> where = new ArrayList<>();
            where.add(RetablissementPersonnel.sourceClause(professionnel));
            if (dateMin != null) {
                where.add("dateparution >= " + Odsql.date(dateMin));
            }
            if (dateMax != null) {
                where.add("dateparution <= " + Odsql.date(dateMax));
            }
            if (departement != null) {
                where.add("numerodepartement = " + Odsql.quote(departement));
            }
            Map<String, String> q = new LinkedHashMap<>();
            q.put("select", CHAMPS_LISTE);
            q.put("where", Odsql.and(where));
            q.put("order_by", "dateparution desc, id desc");
            return q;
        }

        /** L'annonce classée passe-t-elle les filtres locaux (catégorie, tribunal, nom) ? */
        boolean retient(Annonce a, Categorie c) {
            return c != null && categories.contains(c) && contient(a.text("tribunal"), tribunal)
                    && contient(a.text("commercant"), nom);
        }

        private static boolean contient(String texte, String cherche) {
            return cherche == null || RetablissementPersonnel.normalize(texte)
                    .contains(RetablissementPersonnel.normalize(cherche));
        }
    }

    /** Une annonce retenue et sa catégorie. */
    record Classee(Annonce annonce, Categorie categorie) {
    }

    String retablissement(Map<String, Object> args) {
        RpFiltre f = RpFiltre.from(args);
        List<Classee> retenues = new ArrayList<>();
        for (JsonNode r : client.export(f.query())) {
            Annonce a = new Annonce(r, mapper);
            Categorie c = RetablissementPersonnel.classer(a.complementJugement(), a.famille());
            if (f.retient(a, c)) {
                retenues.add(new Classee(a, c));
            }
        }
        return listeRp(retenues, f);
    }

    /** La liste mise en forme : total, répartition, page demandée, suite, avertissement de couverture. */
    static String listeRp(List<Classee> retenues, RpFiltre f) {
        if (retenues.isEmpty()) {
            return "Aucune annonce de rétablissement personnel ou de surendettement ne correspond à ces critères.\n\n"
                    + COUVERTURE;
        }
        int from = Math.min(f.debut(), retenues.size());
        int to = Math.min(retenues.size(), from + f.limite());
        StringBuilder out = new StringBuilder();
        out.append(retenues.size()).append(" annonce(s) au BODACC, les plus récentes d'abord");
        out.append(from == to ? " ; aucune à partir du rang " + from + "." : " (rangs " + (from + 1) + " à " + to + ").");
        out.append("\nRépartition : ").append(repartition(retenues)).append('\n');
        for (int i = from; i < to; i++) {
            out.append('\n').append(i + 1).append(". ").append(ligne(retenues.get(i))).append('\n');
        }
        if (to < retenues.size()) {
            out.append("\n[Suite : rappeler l'outil avec debut=").append(to).append(".]\n");
        }
        return out.append('\n').append(COUVERTURE).toString();
    }

    private static String repartition(List<Classee> retenues) {
        Map<Categorie, Integer> n = new EnumMap<>(Categorie.class);
        retenues.forEach(c -> n.merge(c.categorie(), 1, Integer::sum));
        List<String> parts = new ArrayList<>();
        n.forEach((c, k) -> parts.add(c.code + " " + k));
        return String.join(", ", parts) + ".";
    }

    /** Une annonce dans la liste : date, catégorie, débiteur, tribunal, jugement, extrait, identifiant. */
    static String ligne(Classee c) {
        Annonce a = c.annonce();
        JsonNode j = a.bloc("jugement");
        String texte = a.complementJugement();
        String motif = c.categorie() == Categorie.RP_AVEC_LJ_CLOTURE ? RetablissementPersonnel.motifCloture(texte) : "";
        String rg = RetablissementPersonnel.numeroRg(texte);
        String type = a.text("typeavis");
        String tete = a.text("dateparution") + " · " + c.categorie().libelle
                + (motif.isEmpty() ? "" : " (" + motif + ")")
                + ("annonce".equals(type) || type.isEmpty() ? "" : " · " + a.text("typeavis_lib"));
        String qui = AnnonceFormat.joinNonBlank(" ", a.text("commercant"),
                "(" + AnnonceFormat.joinNonBlank(" ", a.text("cp"), a.text("ville")) + ")").replace(" ()", "");
        String ou = AnnonceFormat.joinNonBlank(" · ", a.text("tribunal"),
                j.path("date").asString("").isEmpty() ? "" : "jugement du " + j.path("date").asString(""),
                rg.isEmpty() ? "" : "RG " + rg);
        return tete + "\n   " + qui + "\n   " + ou + "\n   « " + extrait(texte) + " »\n   id : " + a.id()
                + (a.text("url_complete").isEmpty() ? "" : " · url : " + a.text("url_complete"));
    }

    static String extrait(String texte) {
        String t = texte.strip().replaceAll("\\s+", " ");
        return t.length() <= EXTRAIT ? t : t.substring(0, EXTRAIT) + "…";
    }
}
