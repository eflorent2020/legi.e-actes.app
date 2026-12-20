package app.eactes.legi.importer;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DilaPathTest {

    @Test
    void articleInADelta() {
        DilaPath p = DilaPath.of("20261108-210452/legi/global/code_et_TNC_en_vigueur/code_en_vigueur/LEGI/TEXT/00/00/06/"
                + "07/13/LEGITEXT000006071367/article/LEGI/ARTI/00/00/06/58/46/LEGIARTI000006584697.xml");
        assertThat(p).isEqualTo(new DilaPath(DilaPath.Kind.ARTICLE, "LEGIARTI000006584697", "code_en_vigueur",
                "LEGITEXT000006071367", null));
    }

    @Test
    void texteVersionAndStructOfATnc() {
        String base = "legi/global/code_et_TNC_non_vigueur/TNC_non_vigueur/JORF/TEXT/00/00/33/73/66/JORFTEXT000033736655/";
        assertThat(DilaPath.of(base + "texte/version/LEGITEXT000033839769.xml"))
                .isEqualTo(new DilaPath(DilaPath.Kind.TEXTE_VERSION, "LEGITEXT000033839769", "TNC_non_vigueur",
                        "JORFTEXT000033736655", null));
        assertThat(DilaPath.of(base + "texte/struct/LEGITEXT000033839769.xml").kind())
                .isEqualTo(DilaPath.Kind.TEXTE_STRUCT);
    }

    @Test
    void deletionListLinesHaveNoExtension() {
        DilaPath p = DilaPath.of("legi/global/code_et_TNC_en_vigueur/TNC_en_vigueur/JORF/TEXT/00/00/55/06/90/"
                + "JORFTEXT000055069059/article/LEGI/ARTI/00/00/55/07/06/LEGIARTI000055070695");
        assertThat(p.kind()).isEqualTo(DilaPath.Kind.ARTICLE);
        assertThat(p.id()).isEqualTo("LEGIARTI000055070695");
        assertThat(p.texteDir()).isEqualTo("JORFTEXT000055069059");
    }

    @Test
    void eliEntries() {
        assertThat(DilaPath.of("legi/global/eli/loi_organique/2004/2/27/DOMX0300085L/jo/article_198/versions.xml"))
                .isEqualTo(new DilaPath(DilaPath.Kind.ELI_VERSIONS, null, null, null,
                        "/eli/loi_organique/2004/2/27/DOMX0300085L/jo/article_198"));
        assertThat(DilaPath.eliAlias("legi/global/eli/loi_organique/2004/2/27/2004-192"))
                .contains("/eli/loi_organique/2004/2/27/2004-192");
        assertThat(DilaPath.of("20261108-210452/liste_suppression_legi.dat").kind())
                .isEqualTo(DilaPath.Kind.DELETION_LIST);
        assertThat(DilaPath.of("legi/global/").kind()).isEqualTo(DilaPath.Kind.OTHER);
    }

    @Test
    void decisionEntries() {
        // the full dump has no juri/ prefix, the deltas do
        assertThat(DilaPath.of("capp/global/JURI/TEXT/00/00/06/95/01/JURITEXT000006950181.xml"))
                .isEqualTo(new DilaPath(DilaPath.Kind.DECISION, "JURITEXT000006950181", "capp", "global", null));
        assertThat(DilaPath.of("20261217-214803/juri/capp/global/JURI/TEXT/00/00/06/95/01/JURITEXT000006950181.xml"))
                .isEqualTo(new DilaPath(DilaPath.Kind.DECISION, "JURITEXT000006950181", "capp", "global", null));
        assertThat(DilaPath.of("cass/global/JURI/TEXT/00/00/54/39/24/JURITEXT000054392422.xml"))
                .isEqualTo(new DilaPath(DilaPath.Kind.DECISION, "JURITEXT000054392422", "cass", "global", null));
        assertThat(DilaPath.of("20261217-214803/juri/cass/global/civile/JURI/TEXT/00/00/55/12/80/JURITEXT000055128007.xml"))
                .isEqualTo(new DilaPath(DilaPath.Kind.DECISION, "JURITEXT000055128007", "cass", "civile", null));
        assertThat(DilaPath.of("20261217-214803/liste_suppression_capp.dat").kind())
                .isEqualTo(DilaPath.Kind.DELETION_LIST);
        assertThat(DilaPath.of("20261217-214803/liste_suppression_cass.dat").kind())
                .isEqualTo(DilaPath.Kind.DELETION_LIST);
        assertThat(DilaPath.of("capp/global/JURI/TEXT/00/00/06/95/JURITEXT00695.xml").kind())
                .isEqualTo(DilaPath.Kind.OTHER);   // four digit groups instead of five
    }

    @Test
    void archiveNames() {
        assertThat(DilaArchive.parse("Freemium_legi_global_20261108-140000.tar.gz").orElseThrow().kind())
                .isEqualTo(DilaArchive.Kind.FULL);
        assertThat(DilaArchive.parse("LEGI_20261108-210452.tar.gz").orElseThrow().timestamp())
                .hasToString("2026-11-08T21:04:52");
        assertThat(DilaArchive.parse("Freemium_capp_global_20261108-140000.tar.gz").orElseThrow().dataset())
                .isEqualTo(DilaArchive.Dataset.CAPP);
        assertThat(DilaArchive.parse("CAPP_20261217-214803.tar.gz").orElseThrow())
                .extracting(DilaArchive::kind, DilaArchive::dataset)
                .containsExactly(DilaArchive.Kind.DELTA, DilaArchive.Dataset.CAPP);
        assertThat(DilaArchive.parse("Freemium_cass_global_20261108-140000.tar.gz").orElseThrow().dataset())
                .isEqualTo(DilaArchive.Dataset.CASS);
        assertThat(DilaArchive.parse("CASS_20261217-214803.tar.gz").orElseThrow().dataset())
                .isEqualTo(DilaArchive.Dataset.CASS);
        assertThat(DilaArchive.parse("DILA_LEGI_Presentation_20170824.pdf")).isEmpty();
    }
}
