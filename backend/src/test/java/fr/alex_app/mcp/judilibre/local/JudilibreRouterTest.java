package fr.alex_app.mcp.judilibre.local;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

import fr.alex_app.mcp.mcp.JudilibreUpstream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The MCP tools' source by mode: live, shadow (live + comparison), local (copy, live fallback). */
class JudilibreRouterTest {

    static final JsonMapper M = JsonMapper.builder().build();
    final JudilibreUpstream live = mock(JudilibreUpstream.class);
    final LocalJudilibreSource local = mock(LocalJudilibreSource.class);
    final ShadowComparator shadow = mock(ShadowComparator.class);
    final ShadowComparator.Freshness fresh = mock(ShadowComparator.Freshness.class);
    final JsonNode liveAnswer = M.readTree("{\"from\":\"live\"}");
    final JsonNode localAnswer = M.readTree("{\"from\":\"local\"}");

    JudilibreRouter router(JudilibreBackend b) {
        when(live.get(any(), any())).thenReturn(liveAnswer);
        when(local.get(any(), any())).thenReturn(localAnswer);
        when(fresh.lastSync()).thenReturn(Instant.parse("2026-12-24T23:55:00Z"));
        return new JudilibreRouter(b, live, local, shadow, fresh);
    }

    @Test
    void liveNeToucheJamaisLaCopie() {
        JudilibreRouter r = router(JudilibreBackend.LIVE);
        assertThat(r.get("/search", Map.of())).isEqualTo(liveAnswer);
        assertThat(r.lastSource()).isEqualTo("JUDILIBRE en direct");
        verify(local, never()).get(any(), any());
        verify(shadow, never()).submit(any(), any(), anyInt(), any());
    }

    @Test
    void shadowServitLeLiveEtSoumetLaComparaison() {
        JudilibreRouter r = router(JudilibreBackend.SHADOW);
        assertThat(r.get("/search", Map.of("query", "x"))).isEqualTo(liveAnswer);
        verify(shadow).submit(eq("/search"), any(), eq(200), any());
        when(live.get(eq("/decision"), any())).thenThrow(new JudilibreUpstream.UpstreamException("down", 503));
        assertThatThrownBy(() -> r.get("/decision", Map.of("id", "x"))).as("the user still sees the live error")
                .isInstanceOf(JudilibreUpstream.UpstreamException.class);
        verify(shadow).submit(eq("/decision"), any(), eq(503), any());
        verify(local, never()).get(any(), any());
    }

    @Test
    void localServitLaCopieEtSeReplieSurLeLive() {
        JudilibreRouter r = router(JudilibreBackend.LOCAL);
        assertThat(r.get("/search", Map.of())).isEqualTo(localAnswer);
        assertThat(r.lastSource()).isEqualTo("copie locale du 2026-12-24");
        assertThat(r.get("/export", Map.of())).as("not served locally").isEqualTo(liveAnswer);
        assertThat(r.lastSource()).isEqualTo("JUDILIBRE en direct");

        when(local.get(eq("/decision"), any())).thenThrow(new LocalJudilibreSource.LocalError(404, "absente"));
        assertThat(r.get("/decision", Map.of("id", "new"))).as("published since the last sync").isEqualTo(liveAnswer);

        when(local.get(eq("/stats"), any())).thenThrow(new IllegalStateException("ES down"));
        assertThat(r.get("/stats", Map.of())).isEqualTo(liveAnswer);

        when(local.get(eq("/taxonomy"), any())).thenThrow(new LocalJudilibreSource.LocalError(400, "taxonomie inconnue"));
        assertThatThrownBy(() -> r.get("/taxonomy", Map.of("id", "nope")))
                .isInstanceOfSatisfying(JudilibreUpstream.UpstreamException.class, e -> assertThat(e.status()).isEqualTo(400));

        when(fresh.stale()).thenReturn(true);
        assertThat(r.get("/search", Map.of())).as("copy too old").isEqualTo(liveAnswer);
    }

    @Test
    void shadowEtLocalExigentLIndex() {
        assertThatThrownBy(() -> JudilibreBackend.parse("shadow", false)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ALEX_MCP_JUDILIBRE_INDEX=true");
        assertThatThrownBy(() -> JudilibreBackend.parse("autre", true)).isInstanceOf(IllegalStateException.class);
        assertThat(JudilibreBackend.parse(" Local ", true)).isEqualTo(JudilibreBackend.LOCAL);
        assertThat(JudilibreBackend.parse("live", false)).isEqualTo(JudilibreBackend.LIVE);
    }
}
