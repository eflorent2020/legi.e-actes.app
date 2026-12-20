package app.eactes.legi.importer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What an entry of a DILA archive is, from its path alone. LEGI paths look like
 * {@code [<delta dir>/]legi/global/code_et_TNC_en_vigueur/code_en_vigueur/LEGI/TEXT/00/00/06/07/13/
 * LEGITEXT000006071367/article/LEGI/ARTI/00/00/06/58/46/LEGIARTI000006584697.xml}, or
 * {@code legi/global/eli/<nature>/<y>/<m>/<d>/<nor>/jo/<texte|article_N>/versions.xml} for ELI version lists;
 * CAPP/CASS (jurisprudence) paths look like {@code [<delta dir>/juri/]capp/global/JURI/TEXT/00/00/06/95/01/
 * JURITEXT000006950181.xml} or {@code [<delta dir>/juri/]cass/global/[civile/]JURI/TEXT/…/JURITEXT….xml}
 * (the full dumps have no {@code juri/} prefix, the deltas do; the Cour de cassation files sit under
 * {@code global/} or one of its chambers' branches).
 */
public record DilaPath(Kind kind, String id, String fond, String texteDir, String eli) {

    public enum Kind { ARTICLE, SECTION_TA, TEXTE_VERSION, TEXTE_STRUCT, ELI_VERSIONS, DECISION, DELETION_LIST,
        OTHER }

    private static final Pattern DOC = Pattern.compile(
            "(?:^|/)legi/global/code_et_TNC_[a-z_]+/(code_en_vigueur|code_non_vigueur|TNC_en_vigueur|TNC_non_vigueur)/"
                    + "[A-Z]+/TEXT/(?:\\d\\d/){5}([A-Z]+TEXT\\d+)/(article|section_ta|texte/version|texte/struct)/"
                    + "(?:.*/)?([A-Z]+\\d+)(?:\\.xml)?$");
    private static final Pattern ELI = Pattern.compile("(?:^|/)legi/global(/eli/.+)/versions\\.xml$");

    private static final Pattern ELI_ALIAS = Pattern.compile("(?:^|/)legi/global(/eli/.+)$");
    private static final Pattern JURI = Pattern.compile(
            "(?:^|/)(?:juri/)?(capp|cass)/global/(?:([a-z_]+)/)?JURI/TEXT/(?:\\d\\d/){5}(JURITEXT\\d+)\\.xml$");

    /** A symbolic link of the eli/ tree (alias by text number -> NOR directory), as its /eli/… path. */
    public static java.util.Optional<String> eliAlias(String path) {
        Matcher m = ELI_ALIAS.matcher(path);
        return m.find() ? java.util.Optional.of(m.group(1)) : java.util.Optional.empty();
    }

    public static DilaPath of(String path) {
        Matcher m = DOC.matcher(path);
        if (m.find()) {
            Kind kind = switch (m.group(3)) {
                case "article" -> Kind.ARTICLE;
                case "section_ta" -> Kind.SECTION_TA;
                case "texte/version" -> Kind.TEXTE_VERSION;
                default -> Kind.TEXTE_STRUCT;
            };
            return new DilaPath(kind, m.group(4), m.group(1), m.group(2), null);
        }
        m = ELI.matcher(path);
        if (m.find()) {
            return new DilaPath(Kind.ELI_VERSIONS, null, null, null, m.group(1));
        }
        m = JURI.matcher(path);
        if (m.find()) {
            return new DilaPath(Kind.DECISION, m.group(3), m.group(1),
                    m.group(2) == null ? "global" : m.group(2), null);
        }
        if (path.endsWith("liste_suppression_legi.dat") || path.endsWith("liste_suppression_capp.dat")
                || path.endsWith("liste_suppression_cass.dat")) {
            return new DilaPath(Kind.DELETION_LIST, null, null, null, null);
        }
        return new DilaPath(Kind.OTHER, null, null, null, null);
    }
}
