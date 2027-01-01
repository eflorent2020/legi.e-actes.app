package fr.alex_app.mcp.mcp.bodacc;

import java.util.LinkedHashMap;
import java.util.Map;

import fr.alex_app.mcp.bodacc.Annonce;
import fr.alex_app.mcp.bodacc.AnnonceFormat;
import fr.alex_app.mcp.bodacc.BodaccClient;
import fr.alex_app.mcp.bodacc.Odsql;
import fr.alex_app.mcp.mcp.Params;
import fr.alex_app.mcp.mcp.Texts;
import fr.alex_app.mcp.mcp.Tool;
import fr.alex_app.mcp.mcp.ToolError;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * bodacc_annonce : une annonce BODACC complète par son identifiant ou son URL bodacc.fr.
 */
public final class AnnonceTool {

    private final ObjectMapper mapper;
    private final BodaccClient client;

    public AnnonceTool(ObjectMapper mapper, BodaccClient client) {
        this.mapper = mapper;
        this.client = client;
    }

    public Tool tool() {
        Params params = new Params(mapper)
                .add("id", Params.Param.string("Identifiant de l'annonce (ex. A202602384036 : bulletin, n° de "
                        + "parution, n° d'annonce), ou son URL bodacc.fr.").required())
                .add(Criteres.MASQUER, Criteres.masquerParam())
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
        String text = AnnonceFormat.complete(Criteres.rendue(new Annonce(results.get(0), mapper), args, mapper));
        return Texts.chunk(text, Params.clampInt(args.get("debut"), 0, Integer.MAX_VALUE, 0));
    }
}
