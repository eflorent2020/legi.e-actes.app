package fr.alex_app.mcp.bodacc;

import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.MissingNode;

/**
 * Une annonce BODACC telle que rendue par l'API : les champs simples (date, tribunal, commerçant…) et les
 * blocs structurés, que l'API sert en texte JSON (« listepersonnes », « jugement »…) et qui sont décodés
 * ici. Un bloc absent ou illisible vaut {@link MissingNode}.
 */
public final class Annonce {

    /** Blocs JSON sérialisés en texte dans l'API, dans l'ordre de présentation. */
    public static final List<String> BLOCS = List.of("listepersonnes", "listeetablissements", "jugement", "acte",
            "modificationsgenerales", "radiationaurcs", "depot", "listeprecedentexploitant",
            "listeprecedentproprietaire", "divers", "parutionavisprecedent");

    private final JsonNode record;
    private final ObjectMapper mapper;

    public Annonce(JsonNode record, ObjectMapper mapper) {
        this.record = record;
        this.mapper = mapper;
    }

    /** Un champ simple, "" s'il est absent ou nul. */
    public String text(String field) {
        JsonNode n = record.path(field);
        return n.isNull() || n.isMissingNode() ? "" : n.asString("");
    }

    /** Un bloc structuré décodé ; {@link MissingNode} s'il est absent ou n'est pas du JSON. */
    public JsonNode bloc(String field) {
        String raw = text(field);
        if (raw.isBlank()) {
            return MissingNode.getInstance();
        }
        try {
            return mapper.readTree(raw);
        } catch (RuntimeException e) {
            return MissingNode.getInstance();
        }
    }

    /** La ligne brute de l'API. */
    public JsonNode raw() {
        return record;
    }

    public String id() {
        return text("id");
    }

    public String famille() {
        return text("familleavis");
    }

    /**
     * La première personne concernée (bloc « listepersonnes », objet ou tableau) ; {@link MissingNode} sans
     * personne.
     */
    public JsonNode personne() {
        JsonNode p = bloc("listepersonnes").path("personne");
        return p.isArray() ? p.path(0) : p;
    }

    /** Le texte libre du jugement (« complementJugement »), "" sans jugement. */
    public String complementJugement() {
        return bloc("jugement").path("complementJugement").asString("");
    }
}
