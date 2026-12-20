package app.eactes.legi;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import app.eactes.legi.consult.ArticleService;
import app.eactes.legi.consult.ArticleLinkService;
import app.eactes.legi.consult.SectionService;
import app.eactes.legi.consult.TextService;

/** Web layer only: no Postgres or Elasticsearch needed. */
@WebMvcTest
class LegiApiApplicationTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ArticleService articles;   // data access is covered against the real API by tools/piste/compare.py

    @MockitoBean
    SectionService sections;

    @MockitoBean
    ArticleLinkService links;

    @MockitoBean
    TextService texts;

    @Test
    void rootAnswers() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(jsonPath("$.service").value("legi-api"));
    }

    @Test
    void contractOperationsAnswer501UntilImplemented() throws Exception {
        mvc.perform(post("/legifrance/consult/jorf").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer piste-token-ignored")
                        .content("{\"textCid\":\"JORFTEXT000000886460\"}"))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.error").value("NOT_IMPLEMENTED"))
                .andExpect(jsonPath("$.operation").value("POST /legifrance/consult/jorf"));
        mvc.perform(post("/legifrance/search").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotImplemented());
        mvc.perform(get("/legifrance/misc/commitId")).andExpect(status().isNotImplemented());
    }

    @Test
    void implementedSectionAndLinkEndpointsAnswer() throws Exception {
        // mocked services answer null bodies here; the field-level parity is compare.py's job
        for (String path : new String[] { "/legifrance/consult/getSectionByCid",
                "/legifrance/consult/relatedLinksArticle", "/legifrance/consult/concordanceLinksArticle",
                "/legifrance/consult/sameNumArticle" }) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void unresolvableTextRequestsAnswerPistes400() throws Exception {
        // the mocked TextService resolves nothing (null): the controllers must answer PISTE's 400
        for (String path : new String[] { "/legifrance/consult/legiPart", "/legifrance/consult/lawDecree",
                "/legifrance/consult/code", "/legifrance/consult/code/tableMatieres",
                "/legifrance/consult/legi/tableMatieres", "/legifrance/consult/getCodeWithAncienId" }) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value("Bad Request"));
        }
    }

    @Test
    void servesTheLegifranceContractForThisHost() throws Exception {
        mvc.perform(get("/legifrance-v2.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.swagger").value("2.0"))
                .andExpect(jsonPath("$.info.version").value("2.4.2"))
                .andExpect(jsonPath("$.host").value("api.legi.e-actes.app"))
                .andExpect(jsonPath("$.basePath").value("/"))
                .andExpect(jsonPath("$.securityDefinitions").doesNotExist())
                .andExpect(jsonPath("$.paths['/legifrance/consult/getArticle'].post").exists());
    }

    @Test
    void judilibreOperationsAnswer501UntilImplemented() throws Exception {
        for (String path : new String[] { "/healthcheck", "/scan", "/search", "/stats", "/taxonomy" }) {
            mvc.perform(get("/judilibre" + path))
                    .andExpect(status().isNotImplemented())
                    .andExpect(jsonPath("$.error").value("NOT_IMPLEMENTED"))
                    .andExpect(jsonPath("$.operation").value("GET /judilibre" + path));
        }
        // the three operations with required parameters answer 501 once the parameters are there
        mvc.perform(get("/judilibre/decision").param("id", "605d5b8c6c9bf12f9c2d6e10"))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.operation").value("GET /judilibre/decision"));
        mvc.perform(get("/judilibre/export").param("batch", "0")).andExpect(status().isNotImplemented());
        mvc.perform(get("/judilibre/transactionalhistory").param("date", "2021-01-01"))
                .andExpect(status().isNotImplemented());
        // without the prefix, the JUDILIBRE paths do not exist (the same convention as /legifrance)
        mvc.perform(get("/healthcheck")).andExpect(status().isNotFound());
    }

    @Test
    void servesTheJudilibreContractForThisHost() throws Exception {
        mvc.perform(get("/judilibre.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").value("3.0.2"))
                .andExpect(jsonPath("$.info.version").value("1.2.5"))
                .andExpect(jsonPath("$.tags[0].name").value("judilibre"))
                .andExpect(jsonPath("$.components.securitySchemes").doesNotExist())
                .andExpect(jsonPath("$.paths['/judilibre/search'].get.tags[0]").value("judilibre"))
                .andExpect(jsonPath("$.paths['/judilibre/search'].get.security").doesNotExist());
    }
}
