package fr.alex_app.mcp.bodacc;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Classement des annonces de rétablissement personnel et de surendettement. Le BODACC n'a pas de famille
 * pour elles : elles sont rangées en « Procédures collectives », nature « Autre jugement et ordonnance », et
 * ne se reconnaissent qu'au texte libre du jugement (« Prononce le rétablissement personnel sans LJ »,
 * « Prononce la clôture du rétablissement personnel avec LJ pour insuffisance d'actif », « renvoi devant la
 * commission de surendettement »…). Le rétablissement professionnel (C. com. L.645-1 s.) a sa propre
 * famille ; il est classé à part. Pures, testées.
 */
public final class RetablissementPersonnel {

    /** Catégories, de la plus précise à la plus large (ordre d'essai du classement). */
    public enum Categorie {
        RP_SANS_LJ("rp_sans_lj", "Rétablissement personnel sans liquidation judiciaire"),
        RP_AVEC_LJ_CLOTURE("rp_avec_lj_cloture", "Clôture du rétablissement personnel avec liquidation judiciaire"),
        RP_AVEC_LJ_OUVERTURE("rp_avec_lj_ouverture", "Rétablissement personnel avec liquidation judiciaire (ouverture)"),
        AUTRE_RP("autre_rp", "Autre décision de rétablissement personnel"),
        SURENDETTEMENT("surendettement", "Surendettement (renvoi à la commission, patrimoine personnel de l'entrepreneur individuel)"),
        RETABLISSEMENT_PROFESSIONNEL("retablissement_professionnel", "Rétablissement professionnel (C. com. L.645-1 s.)");

        public final String code;
        public final String libelle;

        Categorie(String code, String libelle) {
            this.code = code;
            this.libelle = libelle;
        }

        public static List<String> codes() {
            return List.of(values()).stream().map(c -> c.code).toList();
        }

        public static Categorie of(String code) {
            return List.of(values()).stream().filter(c -> c.code.equals(code)).findFirst().orElseThrow();
        }
    }

    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");
    private static final Pattern BLANKS = Pattern.compile("\\s+");
    private static final Pattern SANS_LJ = Pattern.compile("retablissement personnel sans (lj|liquidation)");
    private static final Pattern CLOTURE = Pattern.compile("clotur\\w*\\W+(\\w+\\W+){0,4}retablissement personnel");
    private static final Pattern AVEC_LJ = Pattern.compile("retablissement personnel avec (lj|liquidation)");
    private static final Pattern RG = Pattern.compile("(?i)\\bR\\.?G\\.?\\s*(?:n°|no|num[ée]ro)?\\s*:?\\s*(\\d{2}\\s?/\\s?\\d{2,6})");

    /** Sources de la recherche (clause ODSQL) : texte du jugement, et la famille dédiée si demandée. */
    public static String sourceClause(boolean professionnel) {
        List<String> sources = new java.util.ArrayList<>(List.of(
                "search(jugement, \"rétablissement personnel\")",
                "jugement like \"rétablissement personnel\"",
                "jugement like \"surendettement\""));
        if (professionnel) {
            sources.add("familleavis = \"retablissement_professionnel\"");
            sources.add("jugement like \"rétablissement professionnel\"");
        }
        return Odsql.or(sources);
    }

    private RetablissementPersonnel() {
    }

    /**
     * Catégorie d'une annonce d'après le texte du jugement et sa famille ; null si elle ne relève d'aucune
     * (la recherche plein texte ramène aussi, par exemple, « patrimoine personnel »).
     */
    public static Categorie classer(String complementJugement, String famille) {
        String t = normalize(complementJugement);
        if (t.contains("retablissement personnel")) {
            return classerRp(t);
        }
        if (t.contains("surendettement")) {
            return Categorie.SURENDETTEMENT;
        }
        return "retablissement_professionnel".equals(famille) || t.contains("retablissement professionnel")
                ? Categorie.RETABLISSEMENT_PROFESSIONNEL : null;
    }

    private static Categorie classerRp(String t) {
        if (SANS_LJ.matcher(t).find()) {
            return Categorie.RP_SANS_LJ;
        }
        if (CLOTURE.matcher(t).find()) {
            return Categorie.RP_AVEC_LJ_CLOTURE;
        }
        return AVEC_LJ.matcher(t).find() ? Categorie.RP_AVEC_LJ_OUVERTURE : Categorie.AUTRE_RP;
    }

    /** Motif d'une clôture : « insuffisance d'actif », « extinction du passif », sinon "". */
    public static String motifCloture(String complementJugement) {
        String t = normalize(complementJugement);
        if (t.contains("insuffisance d'actif")) {
            return "insuffisance d'actif";
        }
        return t.contains("extinction du passif") ? "extinction du passif" : "";
    }

    /** Numéro RG cité dans le texte (« N° RG : 26/01019 » → « 26/01019 »), sinon "". */
    public static String numeroRg(String complementJugement) {
        Matcher m = RG.matcher(complementJugement == null ? "" : complementJugement);
        return m.find() ? m.group(1).replace(" ", "") : "";
    }

    /**
     * Tous les mots de {@code cherche} figurent-ils dans {@code texte}, dans n'importe quel ordre, ponctuation ignorée ?
     * « TEODORE Carole » est dans « TEODORE, Carole » ; « avignon » dans « Greffe du Tribunal Judiciaire d'Avignon ».
     */
    public static boolean contientMots(String texte, String cherche) {
        String t = " " + normalize(texte).replaceAll("[^\\p{L}\\p{N}]+", " ") + " ";
        for (String mot : normalize(cherche).split("[^\\p{L}\\p{N}]+")) {
            if (!mot.isEmpty() && !t.contains(mot)) {
                return false;
            }
        }
        return true;
    }

    /** Minuscules, sans accents, apostrophes droites, blancs réduits : la forme comparée. */
    public static String normalize(String s) {
        if (s == null) {
            return "";
        }
        String t = ACCENTS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("");
        return BLANKS.matcher(t.toLowerCase(Locale.ROOT).replace('’', '\'')).replaceAll(" ").trim();
    }
}
