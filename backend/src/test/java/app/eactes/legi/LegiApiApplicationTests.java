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
}
