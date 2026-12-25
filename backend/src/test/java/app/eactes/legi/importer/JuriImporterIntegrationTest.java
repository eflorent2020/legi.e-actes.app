package app.eactes.legi.importer;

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
 * The jurisprudence datasets (real DILA decision files of the 2026-12-17 deltas,
 * src/test/resources/capp-archive and cass-archive): full then delta into the production schema,
 * and the isolation from the LEGI tables and between the two fonds.
 */
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class JuriImporterIntegrationTest {

    @Container
    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:19.0-alpine");

    static final Path FIXTURES = Path.of("src/test/resources/capp-archive");
    static final Path CASS = Path.of("src/test/resources/cass-archive");
    static final Path LEGI = Path.of("src/test/resources/legi-archive");
    static final String DEC = "JURITEXT000006950181";
    static final String OTHER = "JURITEXT000006949213";
    static final String CASS_GLOBAL = "JURITEXT000054392422";
    static final String CASS_CIVILE = "JURITEXT000055128007";

    @TempDir
    static Path tmp;
    static ArchiveImporter importer;
    static JdbcTemplate jdbc;

    @BeforeAll
    static void schema() {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(PG.getJdbcUrl());
        ds.setCurrentSchema(app.eactes.legi.Schemas.SEARCH_PATH);
        ds.setUser(PG.getUsername());
        ds.setPassword(PG.getPassword());
        app.eactes.legi.Schemas.flyway(ds).load().migrate();
        importer = new ArchiveImporter(ds, JsonMapper.builder().build(), 2);
        jdbc = new JdbcTemplate(ds);
    }

    @Test
    @Order(1)
    void parsesTheCappArchiveNames() {
        DilaArchive full = DilaArchive.parse("Freemium_capp_global_20261108-140000.tar.gz").orElseThrow();
        assertThat(full.kind()).isEqualTo(DilaArchive.Kind.FULL);
        assertThat(full.dataset()).isEqualTo(DilaArchive.Dataset.CAPP);
        DilaArchive delta = DilaArchive.parse("CAPP_20261217-214803.tar.gz").orElseThrow();
        assertThat(delta.kind()).isEqualTo(DilaArchive.Kind.DELTA);
        assertThat(delta.dataset()).isEqualTo(DilaArchive.Dataset.CAPP);
        assertThat(DilaArchive.parse("Freemium_legi_global_20261108-140000.tar.gz").orElseThrow().dataset())
                .isEqualTo(DilaArchive.Dataset.LEGI);
        assertThat(DilaArchive.parse("CAPP_20261217-214803.zip")).isEmpty();
    }

    @Test
    @Order(2)
    void fullImportKeepsTheLegiDataIntact() throws Exception {
        importer.importArchive(pack(LEGI.resolve("full"), "Freemium_legi_global_20200101-000000.tar.gz"));
        long articles = count("article");
        long textes = count("texte_version");

        ArchiveImporter.Result r = importer.importArchive(
                pack(FIXTURES.resolve("full"), "Freemium_capp_global_20200101-000000.tar.gz"));
        assertThat(r.files()).isEqualTo(2);
        assertThat(r.failed()).isZero();
        assertThat(count("article")).isEqualTo(articles);       // a CAPP full does not touch LEGI
        assertThat(count("texte_version")).isEqualTo(textes);
        assertThat(count("decision")).isEqualTo(2);

        Map<String, Object> d = jdbc.queryForMap("SELECT * FROM decision WHERE id = ?", DEC);
        assertThat(d).containsEntry("fond", "capp").containsEntry("texte_dir", "global")
                .containsEntry("nature", "ARRET").containsEntry("origine", "JURI")
                .containsEntry("juridiction", "Cour d'appel de Douai").containsEntry("formation", "CT0099")
                .containsEntry("ancien_id", "JAX2006X04XDAX0000000003")
                .containsEntry("titre", "Cour d'appel de Douai, CT0099, du 26 avril 2006")
                .containsEntry("publi_bull", false);
        assertThat(d.get("date_dec")).hasToString("2006-04-26");
        assertThat((String) d.get("bloc_textuel")).contains("<p>DOSSIER N 06/00707");
        assertThat(jdbc.queryForObject("SELECT sommaire -> 0 ->> 'texte' FROM decision WHERE id = ?",
                String.class, DEC)).contains("DETENTION PROVISOIRE");
        assertThat(jdbc.queryForObject("SELECT dataset FROM import_run WHERE archive LIKE 'Freemium_capp%'",
                String.class)).isEqualTo("CAPP");
        assertThat(jdbc.queryForObject("SELECT dataset FROM import_run WHERE archive LIKE 'Freemium_legi%'",
                String.class)).isEqualTo("LEGI");
    }

    @Test
    @Order(3)
    void deltaReplacesDeletesAndKeepsLegiWorking() throws Exception {
        ArchiveImporter.Result r = importer.importArchive(
                pack(FIXTURES.resolve("delta"), "CAPP_20200102-000000.tar.gz"));
        assertThat(r.deleted()).isEqualTo(1);
        assertThat(count("decision")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT titre FROM decision WHERE id = ?", String.class, DEC))
                .endsWith("(rectificatif)");
        assertThat(jdbc.queryForObject("SELECT solution FROM decision WHERE id = ?", String.class, DEC))
                .isEqualTo("Rejet");
        assertThat(jdbc.queryForObject("SELECT kind FROM search_outbox WHERE doc_id = ?", String.class,
                "capp:global:" + DEC)).isEqualTo("decision");
        // a deleted decision is queued too, so the index drops it
        assertThat(jdbc.queryForObject("SELECT kind FROM search_outbox WHERE doc_id = ?", String.class,
                "capp:global:" + OTHER)).isEqualTo("decision");
        assertThat(importer.importArchive(tmp.resolve("CAPP_20200102-000000.tar.gz")).skipped()).isTrue();

        // …and a LEGI delta still applies on top, leaving the decisions alone
        importer.importArchive(pack(LEGI.resolve("delta"), "LEGI_20200102-000000.tar.gz"));
        assertThat(jdbc.queryForObject("SELECT etat FROM article WHERE id = ?", String.class,
                "LEGIARTI000006584697")).isEqualTo("ABROGE");
        assertThat(count("decision")).isEqualTo(1);
    }

    @Test
    @Order(4)
    void cassFullKeepsCappAndLegiIntact() throws Exception {
        ArchiveImporter.Result r = importer.importArchive(
                pack(CASS.resolve("full"), "Freemium_cass_global_20200101-000000.tar.gz"));
        assertThat(r.files()).isEqualTo(3);
        assertThat(count("decision")).isEqualTo(4);   // the CAPP decision survives the CASS full
        assertThat(count("article")).isEqualTo(1);
        // DILA ships a few JURITEXT ids twice (cass/global + a chamber branch, different editions);
        // the fixture reproduces it across fonds: every copy is kept, keyed (id, fond, texte_dir)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM decision WHERE id = ?", Integer.class, DEC))
                .isEqualTo(2);

        Map<String, Object> g = jdbc.queryForMap("SELECT * FROM decision WHERE id = ?", CASS_GLOBAL);
        assertThat(g).containsEntry("fond", "cass").containsEntry("texte_dir", "global")
                .containsEntry("juridiction", "Cour de cassation").containsEntry("solution", "Annulation")
                .containsEntry("formation", "ASSEMBLEE_PLENIERE").containsEntry("publi_bull", true);
        assertThat(jdbc.queryForObject("SELECT texte_dir FROM decision WHERE id = ?", String.class, CASS_CIVILE))
                .isEqualTo("civile");
        assertThat(jdbc.queryForObject("SELECT numeros_affaires[1] FROM decision WHERE id = ?", String.class,
                CASS_CIVILE)).isEqualTo("25-15701");
        // the Cour de cassation files carry CITATION liens with empty targets: stored as such
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM decision_lien WHERE source_id = ? AND typelien = 'CITATION'",
                Integer.class, CASS_GLOBAL)).isPositive();
    }

    @Test
    @Order(5)
    void cassDeltaReplacesAndDeletes() throws Exception {
        ArchiveImporter.Result r = importer.importArchive(
                pack(CASS.resolve("delta"), "CASS_20200103-000000.tar.gz"));
        assertThat(r.deleted()).isEqualTo(1);
        assertThat(count("decision")).isEqualTo(3);   // one CAPP + the duplicate + the CASS civile one
        assertThat(jdbc.queryForObject("SELECT titre FROM decision WHERE id = ? AND fond = 'cass'",
                String.class, CASS_CIVILE)).endsWith("(rectificatif)");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM decision WHERE fond = 'capp'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT dataset FROM import_run WHERE archive LIKE 'CASS_%'", String.class))
                .isEqualTo("CASS");
        // the outbox carries the compound key of the decisions (their ids are not unique)
        assertThat(jdbc.queryForObject("SELECT kind FROM search_outbox WHERE doc_id = ?", String.class,
                "cass:civile:" + CASS_CIVILE)).isEqualTo("decision");
    }

    private static long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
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
