package app.eactes.legi.importer;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LegiPathTest {

    @Test
    void articleInADelta() {
        LegiPath p = LegiPath.of("20261108-210452/legi/global/code_et_TNC_en_vigueur/code_en_vigueur/LEGI/TEXT/00/00/06/"
                + "07/13/LEGITEXT000006071367/article/LEGI/ARTI/00/00/06/58/46/LEGIARTI000006584697.xml");
        assertThat(p).isEqualTo(new LegiPath(LegiPath.Kind.ARTICLE, "LEGIARTI000006584697", "code_en_vigueur",
                "LEGITEXT000006071367", null));
    }

    @Test
    void texteVersionAndStructOfATnc() {
        String base = "legi/global/code_et_TNC_non_vigueur/TNC_non_vigueur/JORF/TEXT/00/00/33/73/66/JORFTEXT000033736655/";
        assertThat(LegiPath.of(base + "texte/version/LEGITEXT000033839769.xml"))
                .isEqualTo(new LegiPath(LegiPath.Kind.TEXTE_VERSION, "LEGITEXT000033839769", "TNC_non_vigueur",
                        "JORFTEXT000033736655", null));
        assertThat(LegiPath.of(base + "texte/struct/LEGITEXT000033839769.xml").kind())
                .isEqualTo(LegiPath.Kind.TEXTE_STRUCT);
    }

    @Test
    void deletionListLinesHaveNoExtension() {
        LegiPath p = LegiPath.of("legi/global/code_et_TNC_en_vigueur/TNC_en_vigueur/JORF/TEXT/00/00/55/06/90/"
                + "JORFTEXT000055069059/article/LEGI/ARTI/00/00/55/07/06/LEGIARTI000055070695");
        assertThat(p.kind()).isEqualTo(LegiPath.Kind.ARTICLE);
        assertThat(p.id()).isEqualTo("LEGIARTI000055070695");
        assertThat(p.texteDir()).isEqualTo("JORFTEXT000055069059");
    }

    @Test
    void eliEntries() {
        assertThat(LegiPath.of("legi/global/eli/loi_organique/2004/2/27/DOMX0300085L/jo/article_198/versions.xml"))
                .isEqualTo(new LegiPath(LegiPath.Kind.ELI_VERSIONS, null, null, null,
                        "/eli/loi_organique/2004/2/27/DOMX0300085L/jo/article_198"));
        assertThat(LegiPath.eliAlias("legi/global/eli/loi_organique/2004/2/27/2004-192"))
                .contains("/eli/loi_organique/2004/2/27/2004-192");
        assertThat(LegiPath.of("20261108-210452/liste_suppression_legi.dat").kind())
                .isEqualTo(LegiPath.Kind.DELETION_LIST);
        assertThat(LegiPath.of("legi/global/").kind()).isEqualTo(LegiPath.Kind.OTHER);
    }

    @Test
    void archiveNames() {
        assertThat(DilaArchive.parse("Freemium_legi_global_20261108-140000.tar.gz").orElseThrow().kind())
                .isEqualTo(DilaArchive.Kind.FULL);
        assertThat(DilaArchive.parse("LEGI_20261108-210452.tar.gz").orElseThrow().timestamp())
                .hasToString("2026-11-08T21:04:52");
        assertThat(DilaArchive.parse("DILA_LEGI_Presentation_20170824.pdf")).isEmpty();
    }
}
