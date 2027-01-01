package fr.alex_app.mcp.bodacc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * Mise en forme française d'une annonce BODACC pour un assistant : en-tête (bulletin, numéro, date,
 * famille, tribunal, lien bodacc.fr), puis chaque bloc structuré rendu en « Libellé : valeur » indentés. Les
 * blocs varient selon la famille et le greffe : le rendu est générique, avec des libellés français pour les
 * clés connues et un traitement dédié des adresses, du capital et des immatriculations. Pures, testées.
 */
public final class AnnonceFormat {

    private static final Map<String, String> TITRES_BLOCS = Map.ofEntries(
            Map.entry("listepersonnes", "Personne(s) concernée(s)"),
            Map.entry("listeetablissements", "Établissement(s)"),
            Map.entry("jugement", "Jugement"),
            Map.entry("acte", "Acte"),
            Map.entry("modificationsgenerales", "Modifications"),
            Map.entry("radiationaurcs", "Radiation"),
            Map.entry("depot", "Dépôt"),
            Map.entry("listeprecedentexploitant", "Précédent exploitant"),
            Map.entry("listeprecedentproprietaire", "Précédent propriétaire"),
            Map.entry("divers", "Divers"),
            Map.entry("parutionavisprecedent", "Avis précédent"));

    private static final Map<String, String> LIBELLES = Map.ofEntries(
            Map.entry("typePersonne", "Type"), Map.entry("denomination", "Dénomination"),
            Map.entry("nom", "Nom"), Map.entry("prenom", "Prénom"), Map.entry("nomUsage", "Nom d'usage"),
            Map.entry("nomCommercial", "Nom commercial"), Map.entry("sigle", "Sigle"),
            Map.entry("nationalite", "Nationalité"), Map.entry("activite", "Activité"),
            Map.entry("formeJuridique", "Forme juridique"), Map.entry("capital", "Capital"),
            Map.entry("administration", "Administration"), Map.entry("numeroImmatriculation", "Immatriculation"),
            Map.entry("inscriptionRM", "Répertoire des métiers"),
            Map.entry("adresseSiegeSocial", "Siège social"), Map.entry("adressePP", "Adresse"),
            Map.entry("adresseEtablissementPrincipal", "Établissement principal"), Map.entry("adresse", "Adresse"),
            Map.entry("etablissement", "Établissement"), Map.entry("origineFonds", "Origine du fonds"),
            Map.entry("qualiteEtablissement", "Qualité"), Map.entry("type", "Type"),
            Map.entry("famille", "Famille"), Map.entry("nature", "Nature"), Map.entry("date", "Date"),
            Map.entry("complementJugement", "Texte"), Map.entry("descriptif", "Descriptif"),
            Map.entry("vente", "Vente"), Map.entry("categorieVente", "Catégorie"),
            Map.entry("publiciteLegale", "Publicité légale"), Map.entry("titre", "Titre"),
            Map.entry("opposition", "Oppositions"), Map.entry("creation", "Création"),
            Map.entry("categorieCreation", "Catégorie"), Map.entry("immatriculation", "Immatriculation"),
            Map.entry("categorieImmatriculation", "Catégorie"), Map.entry("dateImmatriculation", "Date d'immatriculation"),
            Map.entry("dateCommencementActivite", "Début d'activité"), Map.entry("dateEffet", "Date d'effet"),
            Map.entry("dateCessationActivitePP", "Cessation d'activité"), Map.entry("commentaire", "Commentaire"),
            Map.entry("dateCloture", "Clôture de l'exercice"), Map.entry("typeDepot", "Type de dépôt"),
            Map.entry("texte", "Texte"), Map.entry("contenuAnnonce", "Contenu"), Map.entry("titreAnnonce", "Titre"),
            Map.entry("nomPublication", "Publication"), Map.entry("numeroParution", "Parution n°"),
            Map.entry("dateParution", "Date de parution"), Map.entry("numeroAnnonce", "Annonce n°"),
            Map.entry("personne", "Personne"), Map.entry("radiationPP", "Radiation"),
            Map.entry("radiationPM", "Radiation"));

    /** Clés sans intérêt pour le lecteur. */
    private static final Set<String> IGNOREES = Set.of("nonInscrit");
    private static final Map<String, String> VALEURS = Map.of("pp", "personne physique", "pm", "personne morale");
    private static final Pattern CAMEL = Pattern.compile("(?<=[a-z])(?=[A-Z])");

    private AnnonceFormat() {
    }

    /** Annonce complète. */
    public static String complete(Annonce a) {
        StringBuilder out = new StringBuilder(entete(a));
        for (String bloc : Annonce.BLOCS) {
            JsonNode n = a.bloc(bloc);
            if (!n.isMissingNode() && !n.isNull()) {
                StringBuilder b = new StringBuilder();
                render(n, 1, b);
                out.append("\n\n").append(TITRES_BLOCS.get(bloc)).append(" :\n").append(b.toString().stripTrailing());
            }
        }
        return out.toString().stripTrailing();
    }

    /** En-tête : « BODACC A n° 4036 du 2026-12-11 — Procédures collectives », identifiants, lieu, lien. */
    static String entete(Annonce a) {
        List<String> lines = new ArrayList<>();
        String type = a.text("typeavis");
        lines.add("BODACC " + a.text("publicationavis") + " n° " + a.text("numeroannonce") + " du "
                + a.text("dateparution") + " — " + a.text("familleavis_lib")
                + (type.isEmpty() || "annonce".equals(type) ? "" : " (" + a.text("typeavis_lib") + ")"));
        lines.add("id : " + a.id());
        addIf(lines, "Tribunal", a.text("tribunal"));
        addIf(lines, "Commerçant", a.text("commercant"));
        addIf(lines, "Lieu", joinNonBlank(" ", a.text("cp"), a.text("ville"))
                + (a.text("numerodepartement").isEmpty() ? ""
                        : " (" + a.text("numerodepartement") + " " + a.text("departement_nom_officiel") + ")"));
        addIf(lines, "url", a.text("url_complete"));
        return String.join("\n", lines);
    }

    /** Rendu indenté d'un nœud : objets en « Libellé : valeur », tableaux en éléments successifs. */
    static void render(JsonNode n, int indent, StringBuilder out) {
        if (n.isArray()) {
            for (JsonNode x : n) {
                render(x, indent, out);
            }
            return;
        }
        if (!n.isObject()) {
            line(out, indent, value(n));
            return;
        }
        for (Map.Entry<String, JsonNode> e : n.properties()) {
            renderField(e.getKey(), e.getValue(), indent, out);
        }
    }

    private static void renderField(String key, JsonNode v, int indent, StringBuilder out) {
        if (IGNOREES.contains(key) || v.isNull() || v.isMissingNode()) {
            return;
        }
        String compact = compact(key, v);
        if (compact != null) {
            line(out, indent, libelle(key) + " : " + compact);
            return;
        }
        line(out, indent, libelle(key) + " :");
        render(v, indent + 1, out);
    }

    /** Valeur sur une ligne : scalaire, adresse, capital, immatriculation ; null si le nœud se déplie. */
    static String compact(String key, JsonNode v) {
        if (v.isValueNode()) {
            return value(v);
        }
        if (!v.isObject()) {
            return null;
        }
        if (key.startsWith("adresse")) {
            return adresse(v);
        }
        if ("capital".equals(key)) {
            return joinNonBlank(" ", v.path("montantCapital").asString(""), v.path("devise").asString(""),
                    v.path("capitalVariable").asString("").isEmpty() ? "" : "(variable)");
        }
        if ("inscriptionRM".equals(key)) {
            return joinNonBlank(" ", v.path("codeRM").asString(""), v.path("numeroDepartement").asString(""),
                    v.path("numeroIdentificationRM").asString(""));
        }
        if ("numeroImmatriculation".equals(key)) {
            return joinNonBlank(" ", v.path("codeRCS").asString(""), greffe(v.path("nomGreffeImmat").asString("")),
                    v.path("numeroIdentification").asString(""));
        }
        return null;
    }

    /** « 7 rue des Magnolias, 84300 CAVAILLON » à partir des éléments d'adresse du BODACC. */
    static String adresse(JsonNode a) {
        String voie = joinNonBlank(" ", a.path("numeroVoie").asString(""), a.path("typeVoie").asString(""),
                a.path("nomVoie").asString(""));
        return joinNonBlank(", ", voie, a.path("complGeographique").asString(""),
                joinNonBlank(" ", a.path("codePostal").asString(""), a.path("ville").asString("")),
                a.path("pays").asString(""));
    }

    private static String greffe(String nom) {
        return nom.isEmpty() || "Non précisé".equalsIgnoreCase(nom) ? "" : nom;
    }

    private static String value(JsonNode v) {
        String s = v.asString("").strip();
        return VALEURS.getOrDefault(s, s);
    }

    /** Libellé français d'une clé ; à défaut, la clé découpée (« dateEffet » → « date effet »). */
    static String libelle(String key) {
        String l = LIBELLES.get(key);
        if (l != null) {
            return l;
        }
        String words = CAMEL.matcher(key).replaceAll(" ").toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private static void line(StringBuilder out, int indent, String text) {
        if (!text.isBlank()) {
            out.append("  ".repeat(indent)).append(text).append('\n');
        }
    }

    private static void addIf(List<String> lines, String label, String value) {
        if (!value.isBlank()) {
            lines.add(label + " : " + value.strip());
        }
    }

    public static String joinNonBlank(String sep, String... parts) {
        List<String> kept = new ArrayList<>();
        for (String p : parts) {
            if (p != null && !p.isBlank()) {
                kept.add(p.strip());
            }
        }
        return String.join(sep, kept);
    }
}
