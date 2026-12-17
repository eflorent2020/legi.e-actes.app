package app.eactes.legi.importer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What an entry of a LEGI archive is, from its path alone. Paths look like
 * {@code [<delta dir>/]legi/global/code_et_TNC_en_vigueur/code_en_vigueur/LEGI/TEXT/00/00/06/07/13/
 * LEGITEXT000006071367/article/LEGI/ARTI/00/00/06/58/46/LEGIARTI000006584697.xml}, or
 * {@code legi/global/eli/<nature>/<y>/<m>/<d>/<nor>/jo/<texte|article_N>/versions.xml} for ELI version lists.
 */
public record LegiPath(Kind kind, String id, String fond, String texteDir, String eli) {

    public enum Kind { ARTICLE, SECTION_TA, TEXTE_VERSION, TEXTE_STRUCT, ELI_VERSIONS, DELETION_LIST, OTHER }

    private static final Pattern DOC = Pattern.compile(
            "(?:^|/)legi/global/code_et_TNC_[a-z_]+/(code_en_vigueur|code_non_vigueur|TNC_en_vigueur|TNC_non_vigueur)/"
                    + "[A-Z]+/TEXT/(?:\\d\\d/){5}([A-Z]+TEXT\\d+)/(article|section_ta|texte/version|texte/struct)/"
                    + "(?:.*/)?([A-Z]+\\d+)(?:\\.xml)?$");
    private static final Pattern ELI = Pattern.compile("(?:^|/)legi/global(/eli/.+)/versions\\.xml$");

    private static final Pattern ELI_ALIAS = Pattern.compile("(?:^|/)legi/global(/eli/.+)$");

    /** A symbolic link of the eli/ tree (alias by text number -> NOR directory), as its /eli/… path. */
    public static java.util.Optional<String> eliAlias(String path) {
        Matcher m = ELI_ALIAS.matcher(path);
        return m.find() ? java.util.Optional.of(m.group(1)) : java.util.Optional.empty();
    }

    public static LegiPath of(String path) {
        Matcher m = DOC.matcher(path);
        if (m.find()) {
            Kind kind = switch (m.group(3)) {
                case "article" -> Kind.ARTICLE;
                case "section_ta" -> Kind.SECTION_TA;
                case "texte/version" -> Kind.TEXTE_VERSION;
                default -> Kind.TEXTE_STRUCT;
            };
            return new LegiPath(kind, m.group(4), m.group(1), m.group(2), null);
        }
        m = ELI.matcher(path);
        if (m.find()) {
            return new LegiPath(Kind.ELI_VERSIONS, null, null, null, m.group(1));
        }
        if (path.endsWith("liste_suppression_legi.dat")) {
            return new LegiPath(Kind.DELETION_LIST, null, null, null, null);
        }
        return new LegiPath(Kind.OTHER, null, null, null, null);
    }
}
