package fr.alex_app.mcp.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import fr.alex_app.mcp.FakePiste;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Client amont JUDILIBRE du serveur MCP : jeton PISTE porté, renouvelé une fois sur 401, réponses cachées
 * (quota), erreurs françaises — sur le faux PISTE des tests web ({@link FakePiste}).
 */
class JudilibreUpstreamTest {

    static final ObjectMapper M = new ObjectMapper();

    @Test
    void messagesDErreurFrancais() {
        assertEquals("Judilibre : requête refusée (400), paramètres invalides. Réponse : champ inconnu",
                JudilibreUpstream.errorMessage(400, null, "champ inconnu"));
        assertTrue(JudilibreUpstream.errorMessage(403, null, "").contains("pas abonée"));
        assertTrue(JudilibreUpstream.errorMessage(429, "15000", "").contains("4 h 10 min"));
        assertTrue(JudilibreUpstream.errorMessage(429, "120", "").contains("2 min"));
        assertTrue(!JudilibreUpstream.errorMessage(429, "Wed, 21 Oct 2026", "").contains("Nouvel essai"),
                "date HTTP : pas de délai inventé");
        assertTrue(JudilibreUpstream.errorMessage(503, null, "").contains("réessayer plus tard"));
        assertTrue(JudilibreUpstream.errorMessage(404, null, "rien").contains("introuvable"));
    }

    @Test
    void jetonPorteRenouveleEtCache() {
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/search", FakePiste.Response.json(200, "{\"total\":0,\"results\":[]}"));
            JudilibreUpstream up = upstream(piste);
            JsonNode r = up.get("/search", Map.of("query", "brevet"));
            assertEquals(0, r.path("total").asInt());
            // deux appels identiques : un seul à l'amont (cache), toujours un seul jeton
            up.get("/search", Map.of("query", "brevet"));
            assertEquals(1, searchCalls(piste));
            assertEquals(1, piste.tokenRequests());
            assertTrue(searchRequests(piste).stream().allMatch(q -> "Bearer fake-token".equals(q.header("Authorization"))),
                    () -> "Bearer présent : " + searchRequests(piste));
            // 401 de l'amont : un renouvellement, pas plus
            FakePiste dying = new FakePiste();
            try {
                dying.route("/judilibre/always401", FakePiste.Response.json(401, "{\"detail\":\"expired\"}"));
                JudilibreUpstream up2 = upstream(dying);
                JudilibreUpstream.UpstreamException e = assertThrows(JudilibreUpstream.UpstreamException.class,
                        () -> up2.get("/always401", Map.of()));
                assertTrue(e.getMessage().contains("refusés (401)"), e.getMessage());
                assertEquals(2, dying.requests().stream().filter(q -> q.path().endsWith("/always401")).count(),
                        "un seul renouvellement : " + searchRequests(dying));
                assertEquals(2, dying.tokenRequests(), "jeton invalidé puis refetché");
            } finally {
                dying.close();
            }
        }
    }

    @Test
    void cacheExpireApresUnJour() {
        assertEquals(Duration.ofDays(1), JudilibreUpstream.CACHE_TTL);
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/search", FakePiste.Response.json(200, "{\"total\":0,\"results\":[]}"));
            MovableClock clock = new MovableClock();
            JudilibreUpstream up = new JudilibreUpstream(M, piste.url() + "/judilibre", piste.oauthUrl(), "id",
                    "secret", clock);
            up.get("/search", Map.of("query", "bail"));
            clock.advance(Duration.ofHours(23));
            up.get("/search", Map.of("query", "bail"));
            assertEquals(1, searchCalls(piste), "moins d'un jour : servie par le cache");
            clock.advance(Duration.ofHours(1));
            up.get("/search", Map.of("query", "bail"));
            assertEquals(2, searchCalls(piste), "un jour écoulé : redemandée à l'amont");
        }
    }

    @Test
    void queryRepeteeEncodeeEtVideOmise() {
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/search", FakePiste.Response.json(200, "{}"));
            Map<String, Object> q = new java.util.LinkedHashMap<>();
            q.put("query", "faute inexcusable");
            q.put("jurisdiction", List.of("cc", "ca"));
            q.put("vide", "");
            upstream(piste).get("/search", q);
            FakePiste.Request r = piste.requests().stream().filter(x -> x.path().endsWith("/search")).findFirst().orElseThrow();
            assertEquals("/judilibre/search", r.path());
            assertEquals("query=faute+inexcusable&jurisdiction=cc&jurisdiction=ca", r.query());
        }
    }

    @Test
    void identifiantsAbsentsErreurLisible() {
        try (FakePiste piste = new FakePiste()) {
            JudilibreUpstream up = new JudilibreUpstream(M, piste.url() + "/judilibre", piste.oauthUrl(), "", "");
            JudilibreUpstream.UpstreamException e = assertThrows(JudilibreUpstream.UpstreamException.class,
                    () -> up.get("/search", Map.of("query", "x")));
            assertTrue(e.getMessage().contains("identifiants PISTE de ce serveur sont absents"), e.getMessage());
        }
    }

    @Test
    void amontInjoignableErreurLisible() {
        try (FakePiste piste = new FakePiste()) {
            piste.dead("/judilibre/search");
            JudilibreUpstream up = upstream(piste);
            JudilibreUpstream.UpstreamException e = assertThrows(JudilibreUpstream.UpstreamException.class,
                    () -> up.get("/search", Map.of("query", "x")));
            assertTrue(e.getMessage().startsWith("Judilibre : l'API en amont n'a pas répondu"), e.getMessage());
        }
    }

    /** Horloge que le test avance : l'expiration du cache se vérifie sans attendre. */
    private static final class MovableClock extends Clock {

        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-24T10:00:00Z"));

        @Override
        public Instant instant() {
            return now.get();
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        void advance(Duration d) {
            now.updateAndGet(i -> i.plus(d));
        }
    }

    private static JudilibreUpstream upstream(FakePiste piste) {
        return new JudilibreUpstream(M, piste.url() + "/judilibre", piste.oauthUrl(), "id", "secret");
    }

    private static int searchCalls(FakePiste piste) {
        return (int) piste.requests().stream().filter(q -> q.path().endsWith("/search")).count();
    }

    private static List<FakePiste.Request> searchRequests(FakePiste piste) {
        return piste.requests().stream().filter(q -> !q.path().contains("oauth")).toList();
    }
}
