package fr.alex_app.mcp.consult;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * An article as the live API answers it in consult/getArticle (rules measured on the PISTE reference responses,
 * backend/src/test/resources/piste/getArticle-*.json).
 */
@Component
class ArticleView {

    static final Set<String> MODIFICATIONS = Set.of("MODIFIE", "MODIFICATION", "ABROGE", "ABROGATION", "CREE",
            "CREATION", "TRANSFERE", "TRANSFERT", "ANNULE", "ANNULATION", "DISJOINT", "DISJONCTION", "PERIME",
            "PEREMPTION", "RECTIFICATION", "DEPLACE", "DEPLACEMENT", "RATIFIE", "RATIFICATION", "CODIFICATION",
            "CODIFIE");
    static final Set<String> CONCORDANCES = Set.of("CONCORDANCE", "CONCORDE");
    private static final Pattern PREFIXED_NUM = Pattern.compile("^[A-Z]+\\*?\\.?\\s*(\\d.*)$");

    private final LegiData data;
    private final Contexte contexte;
    private final ObjectMapper json;

    ArticleView(LegiData data, Contexte contexte, ObjectMapper json) {
        this.data = data;
        this.contexte = contexte;
        this.json = json;
    }

    ObjectNode article(Map<String, Object> a) {
        String id = (String) a.get("id");
        JsonNode ctx = json.readTree(String.valueOf(a.get("contexte")));
        JsonNode versions = json.readTree(String.valueOf(a.get("versions")));
        LocalDate debut = date(a.get("date_debut"));
        LocalDate fin = date(a.get("date_fin"));
        String etat = (String) a.get("etat");
        String html = (String) a.get("bloc_textuel");
        String nota = (String) a.get("nota");
        String texteCid = ctx.path("cid").asString(null);
        JsonNode struct = data.texteStruct(texteCid == null ? "" : texteCid)
                .map(s -> json.readTree(String.valueOf(s.get("versions")))).orElse(json.createArrayNode());

        ObjectNode o = Piste.object();
        o.put("id", id);
        o.putNull("idTexte");
        o.put("type", (String) a.get("type"));
        o.put("texte", Html.text(html));
        o.put("texteHtml", Html.html(html));
        o.put("num", (String) a.get("num"));
        o.put("origine", (String) a.get("origine"));
        o.put("nature", (String) a.get("nature"));
        int index = versionIndex(versions, id);
        o.put("versionArticle", (index + 1) + ".0");
        o.put("etat", etat);
        putMs(o, "dateDebut", debut);
        putMs(o, "dateFin", date(a.get("date_fin")));
        o.put("dateDebutExtension", Piste.END_MS);
        o.put("dateFinExtension", Piste.END_MS);
        o.putNull("inap");
        o.putNull("ordre");
        List<ObjectNode> tms = contexte.titresTM(ctx, debut, Contexte.ARTICLE, false);
        o.set("context", contexte.context(ctx, tms, struct, Contexte.ARTICLE, false));
        o.put("cid", versions.isEmpty() ? id : versions.get(0).path("id").asString(id));
        o.putNull("cidTexte");
        ObjectNode parent = tms.isEmpty() ? null : tms.getLast();
        o.put("sectionParentCid", parent == null ? null : parent.path("cid").asString(null));
        o.put("sectionParentId", parent == null ? null : parent.path("id").asString(null));
        o.put("sectionParentTitre", parent == null ? null : parent.path("titre").asString(null));
        // the section titles that existed at the version's start and were still in place at its end
        // (a level created later, or ended by the version's end, is not in its path; the open end is kept)
        List<String> path = tms.stream().filter(t -> debut != null && startsBy(t, debut) && endsAfter(t, fin))
                .map(t -> t.path("titre").asString("")).toList();
        o.put("fullSectionsTitre", path.isEmpty() || "ABROGE".equals(etat) ? null : String.join(" &gt; ", path));
        o.putNull("refInjection");
        o.put("idTechInjection", "index_DATA_NEXT_ARTICLE_" + id);
        o.putNull("idEli");
        o.putNull("idEliAlias");
        o.putArray("calipsos");
        o.set("textTitles", textTitles(texteCid, ctx, struct));
        o.put("nota", Html.text(nota));
        o.put("notaHtml", Html.html(nota));
        o.putArray("activitePro");
        o.putArray("numeroBrochure");
        o.putNull("numeroBo");
        o.putArray("conteneurs");
        liens(o, data.liens(id, (String) a.get("fond"), (String) a.get("texte_dir")));
        o.set("articleVersions", articleVersions(versions));
        o.set("computedNums", computedNums((String) a.get("num")));
        o.put("versionPrecedente", index > 0 ? versions.get(index - 1).path("id").asString(null) : null);
        o.putNull("conditionDiffere");
        o.putNull("historique");
        o.putNull("surtitre");
        o.putNull("renvoi");
        o.putNull("infosComplementaires");
        o.putNull("infosComplementairesHtml");
        o.putNull("infosRestructurationBranche");
        o.putNull("infosRestructurationBrancheHtml");
        o.put("isMultipleVersions", versions.size() > 1);
        o.put("comporteLiensSP", false);
        return o;
    }

    /** The versions of the text (TEXTELR/VERSIONS): JORF original + LEGI consolidated versions. */
    private ArrayNode textTitles(String cid, JsonNode ctx, JsonNode struct) {
        ArrayNode out = Piste.JSON.arrayNode();
        if (cid == null) {
            return out;
        }
        List<String> ids = new ArrayList<>();
        struct.forEach(v -> ids.add(v.path("id").asString("")));
        Map<String, Map<String, Object>> versions = data.texteVersions(ids);
        Map<String, Object> chronicle = data.texteByCid(List.of(cid)).get(cid);
        for (JsonNode v : struct) {
            String vid = v.path("id").asString(null);
            Map<String, Object> tv = versions.get(vid);
            ObjectNode n = out.addObject();
            n.put("id", vid);
            if (tv != null) {
                n.put("titre", (String) tv.get("titre"));
                n.put("titreLong", (String) tv.get("titrefull"));
                n.put("etat", (String) tv.get("etat"));
                putMs(n, "dateDebut", date(tv.get("date_debut")));
                putMs(n, "dateFin", date(tv.get("date_fin")));
            } else {
                JsonNode t = titreTxt(ctx, vid);
                n.put("titre", t == null ? null : t.path("c_titre_court").asString(null));
                n.put("titreLong", t == null ? null : t.path("titre").asString(null));
                n.put("etat", v.path("etat").asString(""));
                n.put("dateDebut", Piste.ms(v.path("debut").asString(null)));
                n.put("dateFin", Piste.ms(v.path("fin").asString(null)));
            }
            Map<String, Object> m = tv != null ? tv : chronicle;
            n.put("cid", cid);
            LocalDate publi = m == null ? null : Publication.date(m);
            LocalDate texte = m == null ? null : date(m.get("date_texte"));
            putMs(n, "datePubli", publi);
            putMs(n, "datePubliComputed", Piste.END.equals(publi) ? null : publi);
            putMs(n, "dateTexte", texte);
            putMs(n, "dateTexteComputed", Piste.END.equals(texte) ? null : texte);
            n.put("nature", m == null ? null : (String) m.get("nature"));
            n.put("nor", m == null ? "" : orEmpty(m.get("nor")));
            n.put("num", m == null ? "" : orEmpty(m.get("num")));
            n.put("numParution", m == null ? "" : orEmpty(m.get("num_parution")));
            n.put("originePubli", m == null ? "" : Publication.origine(m));
            n.putNull("appliGeo");
            n.putArray("codesNomenclatures");
            n.putNull("visas");
            n.putNull("nota");
            n.putNull("notice");
            n.putNull("travauxPreparatoires");
            n.putNull("signataires");
            n.putArray("dossiersLegislatifs");
            n.putNull("ancienId");
            n.putNull("appellations");
        }
        return out;
    }

    /** LIENS split like the live API: modifications, citations, concordances, the rest. */
    private void liens(ObjectNode o, List<Map<String, Object>> rows) {
        Set<String> targets = new LinkedHashSet<>();
        Set<String> textes = new LinkedHashSet<>();
        for (Map<String, Object> r : rows) {
            if (r.get("id") != null) {
                targets.add((String) r.get("id"));
            }
            if (r.get("cidtexte") != null) {
                textes.add((String) r.get("cidtexte"));
            }
        }
        Map<String, LocalDate> debuts = new java.util.HashMap<>();
        if (!targets.isEmpty()) {
            for (Map<String, Object> t : data.articles(targets)) {
                debuts.put((String) t.get("id"), date(t.get("date_debut")));
            }
        }
        Map<String, Map<String, Object>> publis = textes.isEmpty() ? Map.of() : data.texteByCid(textes);
        // Chronological, like the live API: by publication date of the linked text (stable otherwise).
        rows = new java.util.ArrayList<>(rows);
        rows.sort(java.util.Comparator.comparing((Map<String, Object> r) -> {
            // cidtexte nul ⇒ pas de texte lié. Map.of().get(null) lèverait une NPE : on garde la clé nulle.
            String cid = (String) r.get("cidtexte");
            Map<String, Object> t = cid == null ? null : publis.get(cid);
            return t == null ? null : Publication.date(t);
        }, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        ArrayNode modifs = o.putArray("lienModifications");
        ArrayNode citations = o.putArray("lienCitations");
        ArrayNode concordes = o.putArray("lienConcordes");
        ArrayNode autres = o.putArray("lienAutres");
        for (Map<String, Object> r : rows) {
            String type = (String) r.get("typelien");
            if (MODIFICATIONS.contains(type)) {
                modifs.add(modification(r, debuts, publis));
                continue;
            }
            ArrayNode target = "CITATION".equals(type) ? citations : CONCORDANCES.contains(type) ? concordes : autres;
            ObjectNode n = target.addObject();
            String cible = (String) r.get("id");
            String cidtexte = (String) r.get("cidtexte");
            Map<String, Object> t = cidtexte == null ? null : publis.get(cidtexte);
            LocalDate publi = t == null ? null : Publication.date(t);
            n.put("textCid", (String) r.get("cidtexte"));
            n.put("textTitle", (String) r.get("libelle"));
            n.put("linkType", type);
            n.put("linkOrientation", (String) r.get("sens"));
            n.put("articleNum", orEmpty(r.get("num")));
            n.put("articleId", cible);
            n.put("natureText", (String) r.get("naturetexte"));
            if (target == citations) {
                n.putNull("parentCid");
                n.put("numTexte", (String) r.get("numtexte"));
                putMs(n, "datePubli", publi);
                n.put("dateDebut", debuts.get(cible) == null ? Piste.END_MS : Piste.ms(debuts.get(cible)));
            }
        }
    }

    /**
     * One modification-link entry — the same fields in the article view (lienModifications) and in
     * the text trees (lstLienModification). An article target: its start, or (2999: articles of
     * modifying texts) its text's start; a whole-text target (JORFTEXT…): the open end.
     */
    static ObjectNode modification(Map<String, Object> r, Map<String, LocalDate> debuts,
            Map<String, Map<String, Object>> textes) {
        ObjectNode n = Piste.object();
        String cible = (String) r.get("id");
        String cidtexte = (String) r.get("cidtexte");
        Map<String, Object> t = cidtexte == null ? null : textes.get(cidtexte);
        LocalDate publi = t == null ? null : Publication.date(t);
        LocalDate cibleDebut = debuts.get(cible);
        boolean articleTarget = cible != null && cible.contains("ARTI");
        if (cible == null || cible.isEmpty()) {
            cibleDebut = null;   // a modification without a target document: no date at all
        } else if (!articleTarget) {
            cibleDebut = Piste.END;
        } else if ((cibleDebut == null || Piste.END.equals(cibleDebut)) && t != null
                && date(t.get("date_debut")) != null) {
            cibleDebut = date(t.get("date_debut"));
        }
        n.put("textCid", orEmpty(r.get("cidtexte")));
        n.put("textTitle", (String) r.get("libelle"));
        n.put("linkType", (String) r.get("typelien"));
        n.put("linkOrientation", (String) r.get("sens"));
        n.put("articleNum", orEmpty(r.get("num")));
        n.put("articleId", orEmpty(cible));
        n.put("natureText", orEmpty(r.get("naturetexte")));
        n.put("datePubliTexte", publi == null ? null : publi.toString());
        LocalDate signa = date(r.get("datesignatexte"));
        n.put("dateSignaTexte", signa == null ? null : signa.toString());
        n.put("dateDebutCible", cibleDebut == null ? null : cibleDebut.toString());
        return n;
    }

    private static ArrayNode articleVersions(JsonNode versions) {
        ArrayNode out = Piste.JSON.arrayNode();
        int i = 1;
        for (JsonNode v : versions) {
            ObjectNode n = out.addObject();
            n.put("id", v.path("id").asString(null));
            n.put("etat", v.path("etat").asString(null));
            n.put("version", (i++) + ".0");
            n.put("dateDebut", Piste.ms(v.path("debut").asString(null)));
            n.put("dateFin", Piste.ms(v.path("fin").asString(null)));
            n.putNull("numero");
            n.putNull("ordre");
        }
        return out;
    }

    /** "L641-7" -> ["L641-7", "641-7"]; "1" -> ["1"]. */
    static ArrayNode computedNums(String num) {
        ArrayNode out = Piste.JSON.arrayNode();
        if (num == null) {
            return out;
        }
        out.add(num);
        Matcher m = PREFIXED_NUM.matcher(num);
        if (m.matches()) {
            out.add(m.group(1));
        }
        return out;
    }

    static int versionIndex(JsonNode versions, String id) {
        for (int i = 0; i < versions.size(); i++) {
            if (id.equals(versions.get(i).path("id").asString(null))) {
                return i;
            }
        }
        return 0;
    }

    private static JsonNode titreTxt(JsonNode ctx, String id) {
        for (JsonNode t : ctx.path("titres")) {
            if (t.path("id_txt").asString("").equals(id)) {
                return t;
            }
        }
        return null;
    }

    private static boolean startsBy(JsonNode t, LocalDate at) {
        Long d = Piste.ms(t.path("debut").asString(null));
        return d != null && d <= Piste.ms(at);
    }

    /** PISTE drops a level whose section had ended by the version's end (fin <= dateFin); 2999 is open. */
    private static boolean endsAfter(JsonNode t, LocalDate versionFin) {
        Long f = Piste.ms(t.path("fin").asString(null));
        if (f == null || f == Piste.END_MS) {
            return true;
        }
        return versionFin == null || f > Piste.ms(versionFin);
    }

    static LocalDate date(Object v) {
        return v instanceof Date d ? d.toLocalDate() : v instanceof LocalDate l ? l : null;
    }

    private static void putMs(ObjectNode n, String field, LocalDate d) {
        if (d == null) {
            n.putNull(field);
        } else {
            n.put(field, Piste.ms(d));
        }
    }

    private static String orEmpty(Object v) {
        return v == null ? "" : v.toString();
    }
}
