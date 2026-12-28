package fr.alex_app.mcp.consult;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Régression de la NPE de {@code consult/getArticle} (ArticleView.liens) : un article dont les LIENS n'ont
 * aucun {@code cidtexte} non nul laissait {@code publis = Map.of()}, et le comparateur de tri appelait
 * {@code Map.of().get(null)} → NullPointerException (~2,7 % des articles, TNC non en vigueur surtout).
 * Le chemin MCP {@code legifrance_consulter} partage {@code ArticleService.getArticle} : même plantage.
 */
@Testcontainers
class ArticleServiceIntegrationTest {

    @Container
    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:19.0-alpine");

    static final ObjectMapper M = new ObjectMapper();
    static ArticleService articles;

    @BeforeAll
    static void setUp() {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(PG.getJdbcUrl());
        ds.setCurrentSchema(fr.alex_app.mcp.Schemas.SEARCH_PATH);
        ds.setUser(PG.getUsername());
        ds.setPassword(PG.getPassword());
        fr.alex_app.mcp.Schemas.flyway(ds).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        LegiData data = new LegiData(jdbc);
        articles = new ArticleService(data, new ArticleView(data, new Contexte(data), M), M);

        long run = jdbc.queryForObject("INSERT INTO import_run (archive, kind, archive_ts, status, dataset, "
                + "finished_at) VALUES ('freemium_legi_global_20260101-000000.tar.gz', 'FULL', now(), 'DONE', "
                + "'LEGI', now()) RETURNING id", Long.class);

        // Article 1 : liens SANS cidtexte (le déclencheur de la NPE), contexte vide (pas de texte porteur).
        article(jdbc, run, "LEGIARTI000000000001", "JORFTEXT000000000001", "ABROGE");
        lien(jdbc, "LEGIARTI000000000001", "JORFTEXT000000000001", 0, "CITATION", null, null);
        lien(jdbc, "LEGIARTI000000000001", "JORFTEXT000000000001", 1, "ABROGATION", null, null);

        // Article 2 : un lien AVEC cidtexte vers un texte existant (chemin normal, publis = HashMap).
        article(jdbc, run, "LEGIARTI000000000002", "JORFTEXT000000000002", "VIGUEUR");
        jdbc.update("INSERT INTO texte_version (id, fond, texte_dir, cid, nature, etat, titre, date_publi, "
                + "import_run_id) VALUES ('JORFTEXT000000000002', 'TNC_en_vigueur', 'JORFTEXT000000000002', "
                + "'JORFTEXT000000000002', 'DECRET', 'VIGUEUR', 'Décret test', '2003-09-21', ?)", run);
        lien(jdbc, "LEGIARTI000000000002", "JORFTEXT000000000002", 0, "CITATION", null, "JORFTEXT000000000002");
        lien(jdbc, "LEGIARTI000000000002", "JORFTEXT000000000002", 1, "MODIFIE", null, null);
    }

    @Test
    void liensSansCidtexteNeLeventPlusDeNpe() {
        ObjectNode resp = articles.getArticle("LEGIARTI000000000001");
        JsonNode a = resp.get("article");
        assertThat(a.isObject()).isTrue();
        assertThat(a.get("id").asString()).isEqualTo("LEGIARTI000000000001");
        assertThat(a.get("lienCitations").isArray()).isTrue();
        assertThat(a.get("lienAutres").isArray()).isTrue();
        assertThat(a.get("lienCitations").size()).isEqualTo(1);
    }

    @Test
    void liensAvecCidtexteRestentServis() {
        ObjectNode resp = articles.getArticle("LEGIARTI000000000002");
        JsonNode a = resp.get("article");
        assertThat(a.isObject()).isTrue();
        assertThat(a.get("lienCitations").size()).isEqualTo(1);
        assertThat(a.get("lienCitations").get(0).get("textCid").asString()).isEqualTo("JORFTEXT000000000002");
        assertThat(a.get("lienModifications").size()).isEqualTo(1);
    }

    static void article(JdbcTemplate jdbc, long run, String id, String dir, String etat) {
        jdbc.update("INSERT INTO article (id, fond, texte_dir, num, etat, date_debut, date_fin, contexte, "
                + "versions, import_run_id) VALUES (?, 'TNC_non_vigueur', ?, '3', ?, '1982-01-15', "
                + "'1983-01-07', '{}', CAST(? AS jsonb), ?)", id, dir, etat,
                "[{\"id\":\"" + id + "\",\"etat\":\"" + etat + "\",\"debut\":\"1982-01-15\",\"fin\":\"1983-01-07\"}]",
                run);
    }

    static void lien(JdbcTemplate jdbc, String source, String dir, int position, String type, String id, String cid) {
        jdbc.update("INSERT INTO lien (source_id, source_fond, source_dir, position, typelien, sens, id, cidtexte) "
                + "VALUES (?, 'TNC_non_vigueur', ?, ?, ?, 'source', ?, ?)", source, dir, position, type, id, cid);
    }
}
