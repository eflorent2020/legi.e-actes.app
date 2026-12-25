package fr.alex_app.mcp.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.json.JsonMapper;

/**
 * Full then delta import of real DILA files (src/test/resources/legi-archive, packed into .tar.gz here) into
 * the production schema (Flyway) on the production Postgres image.
 */
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ArchiveImporterIntegrationTest {

    @Container
    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:19.0-alpine");

    static final Path FIXTURES = Path.of("src/test/resources/legi-archive");
    static final String ART = "LEGIARTI000006584697";
    static final String SECTION = "LEGISCTA000006107964";
    static final String TNC = "LEGITEXT000033839769";

    @TempDir
    static Path tmp;
    static ArchiveImporter importer;
    static JdbcTemplate jdbc;

    @BeforeAll
    static void schema() {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(PG.getJdbcUrl());
        ds.setCurrentSchema(fr.alex_app.mcp.Schemas.SEARCH_PATH);
        ds.setUser(PG.getUsername());
        ds.setPassword(PG.getPassword());
        fr.alex_app.mcp.Schemas.flyway(ds).load().migrate();
        importer = new ArchiveImporter(ds, JsonMapper.builder().build(), 2);
        jdbc = new JdbcTemplate(ds);
    }

    @Test
    @Order(1)
    void fullImport() throws Exception {
        Path archive = pack(FIXTURES.resolve("full"), "Freemium_legi_global_20200101-000000.tar.gz");
        ArchiveImporter.Result r = importer.importArchive(archive);

        assertThat(r.files()).isEqualTo(10);   // 8 documents + 2 non-empty ELI versions.xml
        assertThat(r.failed()).isZero();
        assertThat(count("article")).isEqualTo(1);
        assertThat(count("section_ta")).isEqualTo(1);
        assertThat(count("texte_version")).isEqualTo(3);   // the code + the TNC text in two branches
        assertThat(count("texte_struct")).isEqualTo(3);

        Map<String, Object> a = jdbc.queryForMap("SELECT * FROM article WHERE id = ?", ART);
        assertThat(a).containsEntry("fond", "code_en_vigueur").containsEntry("texte_dir", "LEGITEXT000006071367")
                .containsEntry("num", "L641-7").containsEntry("etat", "MODIFIE").containsEntry("type", "AUTONOME")
                .containsEntry("texte_cid", "LEGITEXT000006071367");
        assertThat(a.get("date_fin")).hasToString("2009-05-14");
        assertThat((String) a.get("bloc_textuel")).startsWith("\n<br/>   La reconnaissance d'une appellation d'origine");
        assertThat(jdbc.queryForObject("SELECT jsonb_array_length(versions) FROM article WHERE id = ?", Integer.class, ART))
                .isEqualTo(6);
        assertThat(jdbc.queryForObject(
                "SELECT contexte -> 'tm' -> 5 -> 0 ->> 'titre' FROM article WHERE id = ?", String.class, ART))
                .isEqualTo("Sous-section 2 : L'appellation d'origine.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lien WHERE source_id = ?", Integer.class, ART)).isPositive();

        assertThat(jdbc.queryForList(
                "SELECT id FROM structure_item WHERE parent_id = ? ORDER BY position", String.class, SECTION))
                .startsWith("LEGISCTA000006128391", "LEGISCTA000006128440").hasSize(8);

        // ELI: versions + alias; the empty versions.xml is no error
        assertThat(jdbc.queryForObject("SELECT id FROM eli_version WHERE eli = ?", String.class,
                "/eli/loi_organique/2004/2/27/DOMX0300085L/jo/article_198")).isEqualTo("JORFARTI000001917771");
        assertThat(jdbc.queryForObject("SELECT id FROM eli_version WHERE eli = ?", String.class,
                "/eli/jo/2013/10/30")).isEqualTo("JORFCONT000028133656");   // a JO issue: <ID> root
        assertThat(jdbc.queryForObject("SELECT target FROM eli_alias WHERE alias = ?", String.class,
                "/eli/loi_organique/2004/2/27/2004-192")).isEqualTo("DOMX0300085L");

        // The TNC text is shipped twice (like ~15k documents of the real dump): the non_vigueur copy wins the tie
        assertThat(jdbc.queryForObject("SELECT fond || ' ' || etat FROM texte_courant WHERE id = ?", String.class, TNC))
                .isEqualTo("TNC_non_vigueur ABROGE");
        assertThat(jdbc.queryForList("SELECT fond || ':' || courant FROM texte_version WHERE id = ? ORDER BY fond",
                String.class, TNC)).containsExactly("TNC_en_vigueur:false", "TNC_non_vigueur:true");
        assertThat(jdbc.queryForObject("SELECT courant FROM texte_struct WHERE id = ? AND fond = 'TNC_en_vigueur'",
                Boolean.class, TNC)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM article_courant", Integer.class)).isEqualTo(1);
        // secondary indexes were recreated after the load
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE indexname = 'lien_target_idx'",
                Integer.class)).isEqualTo(1);
        assertThat(status("Freemium_legi_global_20200101-000000.tar.gz")).isEqualTo("DONE");
    }

    @Test
    @Order(2)
    void deltaReplacesAndDeletes() throws Exception {
        long liens = jdbc.queryForObject("SELECT count(*) FROM lien", Long.class);
        Path archive = pack(FIXTURES.resolve("delta"), "LEGI_20200102-000000.tar.gz");
        ArchiveImporter.Result r = importer.importArchive(archive);

        assertThat(r.files()).isEqualTo(1);
        assertThat(r.deleted()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT etat FROM article WHERE id = ?", String.class, ART)).isEqualTo("ABROGE");
        assertThat(count("article")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lien", Long.class)).isEqualTo(liens);   // replaced, not added
        assertThat(count("section_ta")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM structure_item WHERE parent_id = ?", Integer.class, SECTION))
                .isZero();
        assertThat(jdbc.queryForList("SELECT doc_id FROM search_outbox", String.class)).containsExactly(ART);
        assertThat(count("texte_version")).isEqualTo(3);   // untouched

        // single copies stay current after the delta
        assertThat(jdbc.queryForObject("SELECT courant FROM article WHERE id = ?", Boolean.class, ART)).isTrue();

        // applying the same archive again is a no-op
        assertThat(importer.importArchive(archive).skipped()).isTrue();
    }

    @Test
    @Order(3)
    void reimportAppliesEverythingAgain() throws Exception {
        // the plan: the full dump of the directory, then the deltas newer than it
        ImportCommand.Plan plan = ImportCommand.plan(tmp, DilaArchive.Dataset.LEGI);
        assertThat(plan.full().fileName()).isEqualTo("Freemium_legi_global_20200101-000000.tar.gz");
        assertThat(plan.deltas()).extracting(DilaArchive::fileName)
                .containsExactly("LEGI_20200102-000000.tar.gz");

        // both archives are DONE: the importer would skip them — the chronology reset lifts that
        assertThat(status(plan.full().fileName())).isEqualTo("DONE");
        int reset = jdbc.update(
                "UPDATE import_run SET status = 'FAILED', error = 'reset by reimport' WHERE status = 'DONE'");
        assertThat(reset).isEqualTo(2);

        assertThat(importer.importArchive(tmp.resolve(plan.full().fileName())).skipped()).isFalse();
        assertThat(importer.importArchive(tmp.resolve(plan.deltas().getFirst().fileName())).skipped()).isFalse();

        // the re-import rebuilds the same final state (full then delta), chronology DONE again
        assertThat(jdbc.queryForObject("SELECT etat FROM article WHERE id = ?", String.class, ART))
                .isEqualTo("ABROGE");
        assertThat(count("article")).isEqualTo(1);
        assertThat(status(plan.full().fileName())).isEqualTo("DONE");
        assertThat(status("LEGI_20200102-000000.tar.gz")).isEqualTo("DONE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM import_run WHERE status = 'FAILED'", Integer.class))
                .isZero();
    }

    private static int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private static String status(String archive) {
        return jdbc.queryForObject("SELECT status FROM import_run WHERE archive = ?", String.class, archive);
    }

    /** dir -> name.tar.gz with the paths relative to dir (symbolic links kept as such, like DILA's eli/ tree). */
    private static Path pack(Path dir, String name) throws IOException {
        Path out = tmp.resolve(name);
        try (OutputStream o = Files.newOutputStream(out);
                TarArchiveOutputStream tar = new TarArchiveOutputStream(new GzipCompressorOutputStream(o));
                Stream<Path> files = Files.walk(dir)) {
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for (Path p : (Iterable<Path>) files.sorted()::iterator) {
                String rel = dir.relativize(p).toString();
                if (rel.isEmpty() || Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                if (Files.isSymbolicLink(p)) {
                    TarArchiveEntry e = new TarArchiveEntry(rel, TarArchiveEntry.LF_SYMLINK);
                    e.setLinkName(Files.readSymbolicLink(p).toString());
                    tar.putArchiveEntry(e);
                } else {
                    tar.putArchiveEntry(new TarArchiveEntry(p.toFile(), rel));
                    Files.copy(p, tar);
                }
                tar.closeArchiveEntry();
            }
        }
        return out;
    }

}
