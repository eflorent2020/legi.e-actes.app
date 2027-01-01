package fr.alex_app.mcp.bodacc;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Natures normalisées des jugements des procédures collectives, de conciliation et de rétablissement
 * professionnel. La nature DILA est une chaîne libre (une soixantaine de libellés observés) et les greffes
 * des tribunaux judiciaires publient souvent « Autre jugement et ordonnance », la vraie nature n'étant que
 * dans le texte (« Ouvre la procédure de redressement », « Clôture pour insuffisance d'actif »…). Chaque
 * nature a donc des expressions, qui servent deux fois : côté DILA en {@code jugement like "…"} (insensible
 * aux accents et aux apostrophes), puis ici pour vérifier et classer l'annonce reçue. Pures, testées.
 */
public final class Procedures {

    /** Natures, dans l'ordre d'essai du classement (le plus spécifique d'abord). */
    public enum Nature {
        CONCILIATION("conciliation", "Procédure de conciliation"),
        RETABLISSEMENT_PROFESSIONNEL("retablissement_professionnel", "Rétablissement professionnel"),
        ETAT_CREANCES("etat_creances", "Dépôt de l'état des créances, d'une liste de créances, d'un projet de répartition",
                "état des créances", "liste des créances", "projet de répartition", "état de collocation", "avis de dépôt"),
        APPEL("appel", "Arrêt de cour d'appel (confirmation, infirmation, annulation)", "arrêt de la cour d'appel"),
        ADMINISTRATION_PROVISOIRE("administration_provisoire",
                "Administrateur provisoire (copropriété en difficulté, loi du 10 juillet 1965, art. 29-1 s.)",
                "administrateur provisoire", "administration provisoire"),
        SANCTION("sanction", "Faillite personnelle ou interdiction de gérer",
                "faillite personnelle", "interdiction de gérer"),
        CONVERSION_RJ("conversion_rj", "Conversion de la sauvegarde en redressement judiciaire",
                "conversion en redressement", "redressement après conversion",
                "résolution du plan de sauvegarde et le redressement"),
        CONVERSION_LJ("conversion_lj", "Conversion en liquidation judiciaire, résolution du plan",
                "conversion en liquidation", "liquidation judiciaire sur conversion", "résolution du plan"),
        EXTENSION("extension", "Extension de procédure", "extension"),
        CLOTURE_INSUFFISANCE_ACTIF("cloture_insuffisance_actif", "Clôture pour insuffisance d'actif",
                "insuffisance d'actif"),
        CLOTURE_EXTINCTION_PASSIF("cloture_extinction_passif", "Clôture pour extinction du passif",
                "extinction du passif"),
        PLAN_CESSION("plan_cession", "Plan de cession", "plan de cession"),
        PLAN_SAUVEGARDE("plan_sauvegarde", "Plan de sauvegarde (arrêté, modification)", "plan de sauvegarde"),
        PLAN_REDRESSEMENT("plan_redressement", "Plan de redressement (arrêté, modification)",
                "plan de redressement", "plan de continuation"),
        OUVERTURE_SAUVEGARDE("ouverture_sauvegarde", "Ouverture d'une sauvegarde",
                "ouverture d'une procédure de sauvegarde", "ouvre la procédure de sauvegarde"),
        OUVERTURE_RJ("ouverture_rj", "Ouverture d'un redressement judiciaire",
                "ouverture d'une procédure de redressement", "ouvre la procédure de redressement"),
        OUVERTURE_LJ("ouverture_lj", "Ouverture d'une liquidation judiciaire",
                "ouverture de liquidation judiciaire", "ouvre les opérations de la liquidation",
                "ouvre la liquidation judiciaire", "prononce la liquidation judiciaire",
                "prononçant la liquidation judiciaire"),
        CLOTURE_AUTRE("cloture_autre", "Autre clôture, fin de procédure", "clôture", "mettant fin"),
        AUTRE("autre", "Autre jugement ou ordonnance");

        public final String code;
        public final String libelle;
        /** Expressions cherchées dans le jugement (nature et texte) ; vide : reconnue à la famille ou par défaut. */
        public final List<String> expressions;
        private final List<Pattern> patterns;

        Nature(String code, String libelle, String... expressions) {
            this.code = code;
            this.libelle = libelle;
            this.expressions = List.of(expressions);
            this.patterns = this.expressions.stream()
                    .map(e -> Pattern.compile(Pattern.quote(RetablissementPersonnel.normalize(e)))).toList();
        }

        public static List<String> codes() {
            return List.of(values()).stream().map(n -> n.code).toList();
        }

        public static Nature of(String code) {
            return List.of(values()).stream().filter(n -> n.code.equals(code)).findFirst().orElseThrow();
        }

        boolean reconnait(String normalise) {
            return patterns.stream().anyMatch(p -> p.matcher(normalise).find());
        }
    }

    /** Familles d'avis des procédures. */
    public static final List<String> FAMILLES = List.of("collective", "conciliation", "retablissement_professionnel");

    private Procedures() {
    }

    /** Nature normalisée d'une annonce d'après sa famille, la nature DILA et le texte du jugement. */
    public static Nature classer(String famille, String nature, String complement) {
        if ("conciliation".equals(famille)) {
            return Nature.CONCILIATION;
        }
        if ("retablissement_professionnel".equals(famille)) {
            return Nature.RETABLISSEMENT_PROFESSIONNEL;
        }
        String t = RetablissementPersonnel.normalize((nature == null ? "" : nature) + " " + (complement == null ? "" : complement));
        for (Nature n : Nature.values()) {
            if (n.reconnait(t)) {
                return n;
            }
        }
        return Nature.AUTRE;
    }

    /**
     * Clause ODSQL des natures demandées : famille, et pour les natures reconnues au texte, un des
     * {@code jugement like "…"}. « autre » ne se traduit pas côté DILA : la clause se réduit alors aux familles
     * et le tri se fait ici.
     */
    public static String clause(List<Nature> natures) {
        if (natures == null || natures.isEmpty() || natures.contains(Nature.AUTRE)) {
            return famillesClause(FAMILLES);
        }
        List<String> parts = new java.util.ArrayList<>();
        for (Nature n : natures) {
            if (n == Nature.CONCILIATION || n == Nature.RETABLISSEMENT_PROFESSIONNEL) {
                parts.add("familleavis = " + Odsql.quote(n.code));
            } else {
                n.expressions.forEach(e -> parts.add("jugement like " + Odsql.quote(e)));
            }
        }
        boolean texte = natures.stream().anyMatch(n -> !n.expressions.isEmpty());
        String ou = Odsql.or(parts);
        return texte ? Odsql.and(List.of(famillesClause(FAMILLES), ou)) : ou;
    }

    private static String famillesClause(List<String> familles) {
        return Odsql.or(familles.stream().map(f -> "familleavis = " + Odsql.quote(f)).toList());
    }
}
