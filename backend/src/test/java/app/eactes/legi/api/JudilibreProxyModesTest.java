package app.eactes.legi.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import app.eactes.legi.FakePiste;
import app.eactes.legi.judilibre.local.CopyFreshness;
import app.eactes.legi.judilibre.local.JudilibreBackend;
import app.eactes.legi.judilibre.local.JudilibreModeConfig;
import app.eactes.legi.judilibre.local.LocalJudilibreSource;
import app.eactes.legi.judilibre.local.ShadowComparator;
import tools.jackson.databind.json.JsonMapper;

/**
 * The REST proxy by mode (docs/JUDILIBRE-importer.md §11): shadow serves the live answer byte for byte, with no
 * extra PISTE call, and hands it to the comparison; local serves the copy (X-Judilibre-Backend: local) and
 * falls back on live when the copy is stale, fails, or lacks the decision.
 */
class JudilibreProxyModesTest {

    static final JsonMapper M = JsonMapper.builder().build();
    static final String LIVE_SEARCH = "{\"total\":2,\"results\":[{\"id\":\"a\"},{\"id\":\"b\"}],\"took\":3}";

    final FakePiste piste = new FakePiste()
            .route("/judilibre/search", FakePiste.Response.json(200, LIVE_SEARCH).withHeader("x-rate-limit", "[]"))
            .route("/judilibre/decision", FakePiste.Response.json(200, "{\"id\":\"new\"}"))
            .route("/judilibre/scan", FakePiste.Response.json(200, "{\"results\":[]}"));
    final LocalJudilibreSource local = mock(LocalJudilibreSource.class);
    final ShadowComparator shadow = mock(ShadowComparator.class);
    final CopyFreshness fresh = mock(CopyFreshness.class);

    @AfterEach
    void close() {
        piste.close();
    }

    MockMvc mvc(JudilibreBackend backend) {
        when(fresh.lastSync()).thenReturn(Instant.now());
        JudilibreModeConfig.Routing routing = new JudilibreModeConfig.Routing(backend, local,
                backend == JudilibreBackend.SHADOW ? shadow : null, fresh);
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("routing", routing));
        JudilibreProxyController c = new JudilibreProxyController(M, piste.url() + "/judilibre", piste.oauthUrl(), "id",
                "secret", beans.getBeanProvider(JudilibreModeConfig.Routing.class));
        return MockMvcBuilders.standaloneSetup(c).build();
    }

    int searchCalls() {
        return (int) piste.requests().stream().filter(r -> r.path().equals("/judilibre/search")).count();
    }

    @Test
    void shadowServitLeLiveOctetPourOctetSansAppelPisteEnPlus() throws Exception {
        MockHttpServletResponse live = mvc(JudilibreBackend.LIVE).perform(get("/judilibre/search?query=bail")).andReturn()
                .getResponse();
        int afterLive = searchCalls();
        MockHttpServletResponse sh = mvc(JudilibreBackend.SHADOW).perform(get("/judilibre/search?query=bail")).andReturn()
                .getResponse();

        assertThat(sh.getContentAsByteArray()).isEqualTo(live.getContentAsByteArray());
        assertThat(sh.getStatus()).isEqualTo(200);
        assertThat(sh.getHeader("X-Judilibre-Backend")).isEqualTo("live");
        assertThat(searchCalls() - afterLive).as("one live call, as in live mode").isEqualTo(1);
        verify(shadow, timeout(2000)).submit(eq("/search"), any(), eq(200), any());
        verify(local, never()).get(any(), any());
    }

    @Test
    void shadowSignaleUnLiveInjoignableCommeErreurLive() throws Exception {
        try (FakePiste down = new FakePiste().dead("/judilibre/search")) {
            when(fresh.lastSync()).thenReturn(Instant.now());
            StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("routing",
                    new JudilibreModeConfig.Routing(JudilibreBackend.SHADOW, local, shadow, fresh)));
            JudilibreProxyController c = new JudilibreProxyController(M, down.url() + "/judilibre", down.oauthUrl(), "id",
                    "secret", beans.getBeanProvider(JudilibreModeConfig.Routing.class));
            MockHttpServletResponse sh = MockMvcBuilders.standaloneSetup(c).build()
                    .perform(get("/judilibre/search?query=bail")).andReturn().getResponse();
            assertThat(sh.getStatus()).isEqualTo(502);
            verify(shadow, timeout(2000)).submit(eq("/search"), any(), eq(0), any());
        }
    }

    @Test
    void localServitLaCopieEtSeReplie() throws Exception {
        when(local.get(eq("/search"), any())).thenReturn(M.readTree("{\"total\":9,\"results\":[]}"));
        MockMvc mvc = mvc(JudilibreBackend.LOCAL);
        MockHttpServletResponse r = mvc.perform(get("/judilibre/search?query=bail&jurisdiction=ca&jurisdiction=tj"))
                .andReturn().getResponse();
        assertThat(r.getHeader("X-Judilibre-Backend")).isEqualTo("local");
        assertThat(r.getContentAsString()).contains("\"total\":9");
        assertThat(searchCalls()).isZero();
        verify(local).get(eq("/search"), eq(Map.of("query", java.util.List.of("bail"), "jurisdiction",
                java.util.List.of("ca", "tj"))));

        when(local.get(eq("/decision"), any())).thenThrow(new LocalJudilibreSource.LocalError(404, "absente"));
        r = mvc.perform(get("/judilibre/decision?id=new")).andReturn().getResponse();
        assertThat(r.getHeader("X-Judilibre-Backend")).as("published since the last sync").isEqualTo("live");
        assertThat(r.getContentAsString()).contains("\"new\"");

        r = mvc.perform(get("/judilibre/scan")).andReturn().getResponse();
        assertThat(r.getHeader("X-Judilibre-Backend")).as("not served locally").isEqualTo("live");

        when(local.get(eq("/taxonomy"), any())).thenThrow(new LocalJudilibreSource.LocalError(400, "taxonomie inconnue"));
        r = mvc.perform(get("/judilibre/taxonomy?id=nope")).andReturn().getResponse();
        assertThat(r.getStatus()).isEqualTo(400);
        assertThat(r.getHeader("X-Judilibre-Backend")).isEqualTo("local");

        when(fresh.stale()).thenReturn(true);
        r = mvc.perform(get("/judilibre/search?query=bail")).andReturn().getResponse();
        assertThat(r.getHeader("X-Judilibre-Backend")).as("copy too old").isEqualTo("live");
        assertThat(searchCalls()).isEqualTo(1);
    }

    @Test
    void liveSansRoutageNeChangeRien() throws Exception {
        JudilibreProxyController c = new JudilibreProxyController(M, piste.url() + "/judilibre", piste.oauthUrl(), "id",
                "secret", new StaticListableBeanFactory().getBeanProvider(JudilibreModeConfig.Routing.class));
        MockHttpServletResponse r = MockMvcBuilders.standaloneSetup(c).build().perform(get("/judilibre/search?query=x"))
                .andReturn().getResponse();
        assertThat(r.getHeader("X-Judilibre-Backend")).isEqualTo("live");
        verify(shadow, never()).submit(any(), any(), anyInt(), any());
    }
}
