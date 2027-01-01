package fr.alex_app.mcp.bodacc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Masquage des données des personnes physiques d'une annonce (paramètre {@code masquer_personnes} des outils
 * bodacc_*), pour le bac à sable du plugin alex-app.fr : celui-ci remplace ensuite les marques par les jetons de
 * sa copie anonymisée. Pour une annonce qui concerne une personne physique (typePersonne « pp »), avant toute mise
 * en forme :
 * <ul>
 * <li>noms : entourés de marques {@code ⟦P:…⟧} (champs structurés, et leurs occurrences dans les textes libres) ;</li>
 * <li>identifiant de l'annonce : {@code ⟦ID:…⟧} ; URL bodacc.fr et avis précédent retirés ;</li>
 * <li>adresses : réduites à la ville ; code postal retiré ;</li>
 * <li>SIREN, répertoire des métiers, n° RG : retirés, ou remplacés par « [… masqué] » dans les textes.</li>
 * </ul>
 * Les annonces des personnes morales sont rendues telles quelles. Pures, testées.
 */
public final class Masquage {

    public static final String P = "⟦P:";
    public static final String ID = "⟦ID:";
    public static final String FIN = "⟧";

    /** Blocs qui contiennent des personnes. */
    private static final List<String> BLOCS_PERSONNES = List.of("listepersonnes", "listeprecedentexploitant",
            "listeprecedentproprietaire");
    /** Blocs de texte libre, et le chemin de leurs textes. */
    private static final List<String> BLOCS_TEXTE = List.of("jugement", "acte", "modificationsgenerales",
            "radiationaurcs", "depot", "divers", "listeetablissements");

    private static final Pattern RG = Pattern.compile("(?i)\\b(?:N°\\s*)?R\\.?G\\.?\\s*(?:n°|no|num[ée]ro)?\\s*:?\\s*\\d{2}\\s?/\\s?\\d{2,6}");
    private static final Pattern SIREN = Pattern.compile("\\b\\d{3}[ .]?\\d{3}[ .]?\\d{3}(?:[ .]?\\d{5})?\\b");
    private static final Pattern ADRESSE = Pattern.compile("(?i)\\b\\d{1,4}\\s*(?:bis|ter)?\\s*,?\\s*(?:rue|avenue|av\\.|boulevard|bd|chemin|"
            + "place|impasse|allée|allee|route|quai|cours|lotissement|lieu-dit|résidence|residence|square|passage)\\b[^,;.\\n]*");
    private static final Pattern CODE_POSTAL = Pattern.compile("\\b\\d{5}\\b");

    private Masquage() {
    }

    /** L'annonce concerne-t-elle une personne physique ? */
    public static boolean personnePhysique(Annonce a) {
        for (String b : BLOCS_PERSONNES) {
            for (JsonNode p : personnes(a.bloc(b))) {
                if ("pp".equals(p.path("typePersonne").asString(""))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** L'annonce masquée si elle concerne une personne physique, sinon elle-même. */
    public static Annonce masquer(Annonce a, ObjectMapper mapper) {
        if (!personnePhysique(a)) {
            return a;
        }
        ObjectNode r = ((ObjectNode) a.raw()).deepCopy();
        List<String> noms = masquerPersonnes(a, r, mapper);
        List<String> v = variantes(noms);
        for (String b : BLOCS_TEXTE) {
            JsonNode bloc = a.bloc(b);
            if (!bloc.isMissingNode()) {
                r.put(b, mapper.writeValueAsString(masquerTextes(bloc.deepCopy(), v)));
            }
        }
        r.put("id", ID + a.id() + FIN);
        r.remove(List.of("url_complete", "cp", "registre", "parutionavisprecedent"));
        return new Annonce(r, mapper);
    }

    /** Blocs de personnes et champ « commercant » masqués dans {@code r} ; rend les noms rencontrés. */
    private static List<String> masquerPersonnes(Annonce a, ObjectNode r, ObjectMapper mapper) {
        List<String> noms = new ArrayList<>();
        for (String b : BLOCS_PERSONNES) {
            JsonNode bloc = a.bloc(b);
            if (bloc.isMissingNode()) {
                continue;
            }
            JsonNode copie = bloc.deepCopy();
            personnes(copie).forEach(p -> masquerPersonne((ObjectNode) p, noms));
            r.put(b, mapper.writeValueAsString(copie));
        }
        String commercant = a.text("commercant");
        if (!commercant.isBlank()) {
            noms.add(commercant);
            r.put("commercant", P + commercant + FIN);
        }
        return noms;
    }

    /** Personne d'un bloc : noms marqués, adresses réduites à la ville, immatriculations retirées (pp seulement). */
    private static void masquerPersonne(ObjectNode p, List<String> noms) {
        if (!"pp".equals(p.path("typePersonne").asString(""))) {
            return;
        }
        String nom = AnnonceFormat.joinNonBlank(" ", p.path("nom").asString(""), p.path("prenom").asString(""));
        if (!nom.isEmpty()) {
            noms.add(nom);
            noms.add(p.path("nom").asString(""));
            p.put("nom", P + nom + FIN);
            p.remove("prenom");
        }
        String usage = p.path("nomUsage").asString("");
        if (!usage.isEmpty()) {
            noms.add(usage);
            p.put("nomUsage", P + usage + FIN);
        }
        p.remove(List.of("numeroImmatriculation", "inscriptionRM"));
        for (String k : List.of("adressePP", "adresseSiegeSocial", "adresseEtablissementPrincipal", "adresse")) {
            reduireAdresse(p, k);
        }
    }

    private static void reduireAdresse(ObjectNode parent, String key) {
        JsonNode adr = parent.path(key);
        if (adr.isObject()) {
            String ville = adr.path("ville").asString("");
            ObjectNode v = parent.putObject(key);
            if (!ville.isEmpty()) {
                v.put("ville", ville);
            }
        }
    }

    /** Textes d'un bloc (récursivement) : noms marqués, adresses, SIREN et n° RG masqués ; adresses structurées réduites. */
    private static JsonNode masquerTextes(JsonNode n, List<String> noms) {
        if (n.isArray()) {
            n.forEach(x -> masquerTextes(x, noms));
        } else if (n.isObject()) {
            ObjectNode o = (ObjectNode) n;
            new ArrayList<>(o.propertyNames()).forEach(k -> masquerChamp(o, k, noms));
        }
        return n;
    }

    private static void masquerChamp(ObjectNode o, String k, List<String> noms) {
        JsonNode v = o.get(k);
        if (k.startsWith("adresse") && v.isObject()) {
            reduireAdresse(o, k);
        } else if (v.isString()) {
            o.put(k, masquerTexte(v.asString(), noms));
        } else {
            masquerTextes(v, noms);
        }
    }

    /** Un texte libre masqué : n° RG, adresses, SIREN, codes postaux, puis noms connus marqués. (pure, testée) */
    public static String masquerTexte(String texte, List<String> noms) {
        String t = RG.matcher(texte).replaceAll("[RG masqué]");
        t = ADRESSE.matcher(t).replaceAll("[adresse masquée]");
        t = SIREN.matcher(t).replaceAll("[SIREN masqué]");
        t = CODE_POSTAL.matcher(t).replaceAll("[code postal masqué]");
        for (String nom : noms) {
            t = marquer(t, nom);
        }
        return t;
    }

    /** Occurrences de {@code nom} (casse ignorée, hors marques déjà posées) entourées de ⟦P:…⟧. */
    private static String marquer(String texte, String nom) {
        Matcher m = Pattern.compile("(?iu)(?<![\\p{L}:])" + Pattern.quote(nom) + "(?![\\p{L}⟧])").matcher(texte);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(P + m.group() + FIN));
        }
        m.appendTail(out);
        return out.toString();
    }

    /**
     * Noms à chercher dans les textes, les plus longs d'abord (« DUPONT Jeanne » avant « DUPONT ») : chaque nom
     * connu, « NOM, Prénom » écrit aussi « NOM Prénom » et « Prénom NOM » ; les noms de moins de 3 lettres écartés.
     */
    static List<String> variantes(List<String> noms) {
        Set<String> v = new LinkedHashSet<>();
        for (String n : noms) {
            String s = n.strip();
            if (s.length() < 3) {
                continue;
            }
            v.add(s);
            String[] parts = s.split("\\s*,\\s*", 2);
            if (parts.length == 2) {
                v.add(parts[0] + " " + parts[1]);
                v.add(parts[1] + " " + parts[0]);
                v.add(parts[0]);
            }
        }
        List<String> out = new ArrayList<>(v.stream().filter(x -> x.length() >= 3).toList());
        out.sort(Comparator.comparingInt(String::length).reversed());
        return out;
    }

    private static List<JsonNode> personnes(JsonNode bloc) {
        JsonNode p = bloc.path("personne");
        List<JsonNode> out = new ArrayList<>();
        if (p.isArray()) {
            p.forEach(out::add);
        } else if (p.isObject()) {
            out.add(p);
        }
        return out;
    }
}
