package fr.alex_app.mcp.bodacc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import tools.jackson.databind.JsonNode;

/**
 * Historique d'une entreprise au BODACC (toutes les annonces d'un SIREN) : une synthèse — identité, volume
 * par famille, immatriculation, dernier dépôt des comptes, procédures, radiation — puis la chronologie.
 * Ne décrit que ce qui a été publié : la situation actuelle se vérifie au registre. Pures, testées.
 */
public final class Historique {

    /** Familles d'avis (codes de l'API) et leurs libellés, dans l'ordre d'affichage du BODACC. */
    public static final Map<String, String> FAMILLES = familles();

    /** Familles des procédures (collectives, de conciliation, de rétablissement professionnel). */
    private static final List<String> PROCEDURES = List.of("collective", "conciliation", "retablissement_professionnel");

    public static final String AVERTISSEMENT = "Synthèse des seules annonces publiées au BODACC, à leur date de "
            + "parution : la situation actuelle de l'entreprise se vérifie au registre (RCS, RNE).";

    private Historique() {
    }

    private static Map<String, String> familles() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("vente", "Ventes et cessions");
        m.put("immatriculation", "Immatriculations");
        m.put("creation", "Créations");
        m.put("collective", "Procédures collectives");
        m.put("conciliation", "Procédures de conciliation");
        m.put("retablissement_professionnel", "Procédures de rétablissement professionnel");
        m.put("modification", "Modifications diverses");
        m.put("radiation", "Radiations");
        m.put("dpc", "Dépôts des comptes");
        m.put("cbc", "Dépôt des rapports relatifs à l'impôt sur les bénéfices");
        m.put("divers", "Annonces diverses");
        return java.util.Collections.unmodifiableMap(m);
    }

    /** Synthèse d'un historique ; {@code recentes} : les annonces, les plus récentes d'abord (non vide). */
    public static String synthese(String siren, List<Annonce> recentes) {
        List<String> l = new ArrayList<>();
        l.add(AnnonceFormat.joinNonBlank(" — ", dernier(recentes, a -> AnnonceFormat.nom(a.personne())),
                "SIREN " + siren.substring(0, 3) + " " + siren.substring(3, 6) + " " + siren.substring(6)));
        add(l, "Forme juridique", dernier(recentes, a -> a.personne().path("formeJuridique").asString("")));
        add(l, "Activité", dernier(recentes, a -> activite(a.personne())));
        add(l, "Adresse", dernier(recentes, a -> adresse(a.personne())));
        l.add("Annonces : " + recentes.size() + " (" + repartition(recentes) + ")");
        Annonce premiere = recentes.get(recentes.size() - 1);
        l.add("Première annonce : " + premiere.text("dateparution") + " — " + premiere.text("familleavis_lib"));
        Annonce immat = plusAncienne(recentes, a -> List.of("immatriculation", "creation").contains(a.famille()));
        add(l, "Immatriculation ou création publiée", immat == null ? "" : immat.text("dateparution"));
        add(l, "Dernier dépôt des comptes", dernierDepot(recentes));
        add(l, "Procédures", procedures(recentes));
        Annonce radiation = premiere(recentes, a -> "radiation".equals(a.famille()));
        add(l, "Radiation publiée", radiation == null ? "" : radiation.text("dateparution"));
        return String.join("\n", l) + "\n" + AVERTISSEMENT;
    }

    private static String activite(JsonNode p) {
        String a = p.path("activite").asString("");
        return "Non précisé".equalsIgnoreCase(a) ? "" : a;
    }

    private static String adresse(JsonNode p) {
        for (String k : List.of("adresseSiegeSocial", "adressePP", "adresseEtablissementPrincipal")) {
            if (p.has(k)) {
                return AnnonceFormat.adresse(p.path(k));
            }
        }
        return "";
    }

    /** « modification 67, dpc 39, vente 1 » : par famille, dans l'ordre du BODACC. */
    static String repartition(List<Annonce> annonces) {
        Map<String, Integer> n = new LinkedHashMap<>();
        FAMILLES.keySet().forEach(f -> n.put(f, 0));
        annonces.forEach(a -> n.merge(a.famille(), 1, Integer::sum));
        List<String> parts = new ArrayList<>();
        n.forEach((f, k) -> {
            if (k > 0) {
                parts.add(f + " " + k);
            }
        });
        return String.join(", ", parts);
    }

    private static String dernierDepot(List<Annonce> recentes) {
        Annonce d = premiere(recentes, a -> "dpc".equals(a.famille()));
        if (d == null) {
            return "";
        }
        String cloture = d.bloc("depot").path("dateCloture").asString("");
        return (cloture.isEmpty() ? "" : "exercice clos le " + cloture + ", ") + "publié le " + d.text("dateparution");
    }

    /** « 2 annonce(s) ; la plus récente : 2026-12-03, jugement du 2026-10-16 — <résumé> » ; "" sans procédure. */
    static String procedures(List<Annonce> recentes) {
        List<Annonce> p = recentes.stream().filter(a -> PROCEDURES.contains(a.famille())).toList();
        if (p.isEmpty()) {
            return "";
        }
        Annonce last = p.get(0);
        String date = last.bloc("jugement").path("date").asString("");
        return p.size() + " annonce(s) ; la plus récente : " + last.text("dateparution")
                + (date.isEmpty() ? "" : ", jugement du " + date) + " — " + AnnonceFormat.resume(last);
    }

    /** Valeur de la plus récente annonce qui en a une, "" sinon. */
    private static String dernier(List<Annonce> recentes, java.util.function.Function<Annonce, String> f) {
        for (Annonce a : recentes) {
            String v = f.apply(a);
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return "";
    }

    private static Annonce premiere(List<Annonce> recentes, Predicate<Annonce> p) {
        return recentes.stream().filter(p).findFirst().orElse(null);
    }

    private static Annonce plusAncienne(List<Annonce> recentes, Predicate<Annonce> p) {
        return recentes.stream().filter(p).reduce((x, y) -> y).orElse(null);
    }

    private static void add(List<String> lines, String label, String value) {
        if (value != null && !value.isBlank()) {
            lines.add(label + " : " + value);
        }
    }
}
