package fr.alex_app.mcp.mcp.bodacc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import fr.alex_app.mcp.bodacc.AnnonceFormat;
import fr.alex_app.mcp.bodacc.BodaccClient;
import fr.alex_app.mcp.bodacc.Historique;
import fr.alex_app.mcp.bodacc.Procedures;
import fr.alex_app.mcp.bodacc.RetablissementPersonnel;
import fr.alex_app.mcp.bodacc.RetablissementPersonnel.Categorie;
import fr.alex_app.mcp.mcp.Params;
import fr.alex_app.mcp.mcp.Tool;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * bodacc_referentiel : valeurs des filtres des outils bodacc_* et glossaire officiel de la DILA.
 */
public final class ReferentielTool {

    static final List<String> REFERENTIELS = List.of("familles", "types_avis", "bulletins", "natures_procedures",
            "categories_rp", "glossaire");

    private final ObjectMapper mapper;
    private final BodaccClient client;

    public ReferentielTool(ObjectMapper mapper, BodaccClient client) {
        this.mapper = mapper;
        this.client = client;
    }

    public Tool tool() {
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
}
