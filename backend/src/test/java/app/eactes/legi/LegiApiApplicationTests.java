package app.eactes.legi;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Web layer only: no Postgres or Elasticsearch needed. */
@WebMvcTest
class LegiApiApplicationTests {

    @Autowired
    MockMvc mvc;

    @Test
    void rootAnswers() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(jsonPath("$.service").value("legi-api"));
    }

    @Test
    void contractOperationsAnswer501UntilImplemented() throws Exception {
        mvc.perform(post("/consult/getArticle").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer piste-token-ignored")
                        .content("{\"id\":\"LEGIARTI000006584697\"}"))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.error").value("NOT_IMPLEMENTED"))
                .andExpect(jsonPath("$.operation").value("POST /consult/getArticle"));
        mvc.perform(post("/search").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotImplemented());
        mvc.perform(get("/misc/commitId")).andExpect(status().isNotImplemented());
        // an operation that only exists since contract 2.4.2
        mvc.perform(post("/consult/legi/tableMatieres").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotImplemented());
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
                .andExpect(jsonPath("$.paths['/consult/getArticle'].post").exists());
    }
}
