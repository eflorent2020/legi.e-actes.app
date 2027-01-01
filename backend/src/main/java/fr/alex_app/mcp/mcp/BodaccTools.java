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
import fr.alex_app.mcp.bodacc.Odsql;
import fr.alex_app.mcp.bodacc.RetablissementPersonnel;
import fr.alex_app.mcp.bodacc.RetablissementPersonnel.Categorie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Outils MCP BODACC (Bulletin officiel des annonces civiles et commerciales), servis en direct par l'API
 * ouverte de la DILA ({@link BodaccClient}) : une annonce complète par son identifiant, et les annonces de
 * rétablissement personnel et de surendettement, classées. Conception : docs/BODACC-conception.md.
 *
 * Les filtres nominatifs (nom, tribunal) sont appliqués ici, après réception : aucun nom de personne n'est
 * envoyé à l'API de la DILA.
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
        this.tools = List.of(annonceTool(), retablissementTool());
    }

    public List<Tool> tools() {
        return tools;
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
