package app.eactes.legi.judilibre;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import app.eactes.legi.FakePiste;
import app.eactes.legi.piste.PisteAuth;
import tools.jackson.databind.ObjectMapper;

/**
 * Le client PISTE de l'importeur contre le faux PISTE : refus de quota (Retry-After court, long, absent ;
 * 403/503 « quota »), pannes passagères, 401, 404, lecture en flux de /scan, comptage de chaque appel.
 */
class JudilibreClientTest {

    static final ObjectMapper M = new ObjectMapper();
    static final String RATE = "[{\"window\":4356,\"type\":\"throttle\",\"remaining\":999967},"
            + "{\"window\":0,\"type\":\"throttle\",\"remaining\":19}]";

    record Recorded(Scope scope, long bytes, String rateLimit) {
    }

    final List<Recorded> usage = new CopyOnWriteArrayList<>();
    final TestTime time = new TestTime(Instant.parse("2026-12-24T10:00:00Z"));

    JudilibreClient client(FakePiste piste) {
        HttpClient http = HttpClient.newHttpClient();
        JudilibreRateLimiter limiter = new JudilibreRateLimiter(time, time, JudilibreRateLimiterTest.defaults());
        return new JudilibreClient(piste.url() + "/judilibre", new PisteAuth(piste.oauthUrl(), "id", "s", http, M),
                http, M, limiter, (s, b, r) -> usage.add(new Recorded(s, b, r)), time, time, () -> 0.5);
    }

    @Test
    void scanLuEnFluxEtCompte() throws Exception {
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/scan", FakePiste.Response.json(200, "{\"query\":{\"x\":[1,{\"y\":2}]},"
                    + "\"total\":3,\"took\":5,\"results\":[{\"id\":\"a\",\"zones\":{\"x\":[{\"start\":0}]}},"
                    + "{\"id\":\"b\"}],\"next_batch\":\"jurisdiction=cc&searchAfter=0%26123%26b\"}")
                    .withHeader("x-rate-limit", RATE));
            JudilibreClient.ScanBatch b = client(piste).scan(Scope.FULL, "jurisdiction=cc&batch_size=1000");
            assertEquals(List.of("a", "b"), b.results().stream().map(r -> r.path("id").asString("")).toList());
            assertEquals(3, b.total());
            assertEquals("jurisdiction=cc&searchAfter=0%26123%26b", b.nextBatch(), "next_batch réutilisé tel quel");
            assertEquals(1, usage.size());
            assertEquals(RATE, usage.getFirst().rateLimit());
            assertEquals("Bearer fake-token", piste.requests().stream().filter(r -> r.path().endsWith("/scan"))
                    .findFirst().orElseThrow().header("Authorization"));
        }
    }

    @Test
    void finDeScanSansCurseur() throws Exception {
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/scan", FakePiste.Response.json(200, "{\"results\":[],\"next_batch\":null}"));
            assertNull(client(piste).scan(Scope.FULL, "q=1").nextBatch());
        }
    }

    @Test
    void retryAfterCourtAttenteEtNouvelEssai() throws Exception {
        try (FakePiste piste = new FakePiste()) {
            AtomicInteger n = new AtomicInteger();
            piste.route("/judilibre/stats", r -> n.incrementAndGet() == 1
                    ? FakePiste.Response.json(429, "{}").withHeader("Retry-After", "30")
                    : FakePiste.Response.json(200, "{\"ok\":1}"));
            assertEquals(1, client(piste).get(Scope.DELTA, "/stats").orElseThrow().path("ok").asInt());
            assertTrue(time.sleeps.contains(Duration.ofSeconds(30)), () -> "attentes " + time.sleeps);
            assertEquals(2, usage.size(), "chaque réponse est comptée, refus compris");
        }
    }

    @Test
    void retryAfterLongPauseCommune() {
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/stats", FakePiste.Response.json(429, "{}").withHeader("Retry-After", "3600"));
            QuotaPauseException e = assertThrows(QuotaPauseException.class,
                    () -> client(piste).get(Scope.FULL, "/stats"));
            assertTrue(e.shared(), "refus de PISTE : fenêtre commune");
            assertEquals(time.instant().plusSeconds(3600), e.until());
            assertEquals(1, piste.requests().stream().filter(r -> r.path().endsWith("/stats")).count(),
                    "pas de boucle serrée");
        }
    }

    @Test
    void refusSansRetryAfterTroisEssaisEspacesPuisPause() {
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/stats", FakePiste.Response.json(503, "{\"message\":\"Quota exceeded\"}"));
            QuotaPauseException e = assertThrows(QuotaPauseException.class,
                    () -> client(piste).get(Scope.DELTA, "/stats"));
            assertEquals("http_503", e.reason());
            assertTrue(time.sleeps.containsAll(List.of(Duration.ofSeconds(5), Duration.ofSeconds(30),
                    Duration.ofSeconds(120))), () -> "attentes " + time.sleeps);
            assertEquals(4, piste.requests().stream().filter(r -> r.path().endsWith("/stats")).count());
        }
    }

    @Test
    void quatreCentTroisQuotaCommeQuatreCentVingtNeuf() {
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/stats", FakePiste.Response.json(403, "API rate limit exceeded")
                    .withHeader("Retry-After", "600"));
            assertTrue(assertThrows(QuotaPauseException.class, () -> client(piste).get(Scope.DELTA, "/stats"))
                    .shared());
        }
    }

    @Test
    void pannePassagereReprisesPuisIndisponible() {
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/scan", FakePiste.Response.json(502, "bad gateway"));
            assertThrows(JudilibreClient.UnavailableException.class, () -> client(piste).scan(Scope.FULL, "q=1"));
            assertEquals(JudilibreClient.TRANSIENT_ATTEMPTS,
                    piste.requests().stream().filter(r -> r.path().endsWith("/scan")).count());
            assertTrue(time.sleeps.stream().allMatch(d -> d.compareTo(Duration.ofSeconds(90)) <= 0));
        }
    }

    @Test
    void unRenouvellementSur401EtVideSur404() throws Exception {
        try (FakePiste piste = new FakePiste()) {
            AtomicInteger n = new AtomicInteger();
            piste.route("/judilibre/decision", r -> n.incrementAndGet() == 1 ? FakePiste.Response.json(401, "{}")
                    : FakePiste.Response.json(404, "{}"));
            assertFalse(client(piste).get(Scope.DELTA, "/decision?id=x").isPresent());
            assertEquals(2, piste.tokenRequests(), "jeton invalidé puis redemandé une fois");
        }
    }

    @Test
    void quatreCentDeLaPasserellePisteEstPassager() throws Exception {
        try (FakePiste piste = new FakePiste()) {
            AtomicInteger n = new AtomicInteger();
            piste.route("/judilibre/decision", r -> n.incrementAndGet() == 1
                    ? FakePiste.Response.json(400,
                            "{\n \"ErrorDescription\" : \"Environnement non configuré\",\n \"ErrorCode\" : \"400\"\n}")
                    : FakePiste.Response.json(200, "{\"id\":\"x\"}"));
            assertTrue(client(piste).get(Scope.DELTA, "/decision?id=x").isPresent());
            assertEquals(2, n.get(), "repris après le 400 de la passerelle");
        }
    }

    @Test
    void autreErreurClienteRemonte() {
        try (FakePiste piste = new FakePiste()) {
            piste.route("/judilibre/stats", FakePiste.Response.json(400, "{\"errors\":[\"keys\"]}"));
            assertThrows(IllegalStateException.class, () -> client(piste).get(Scope.DELTA, "/stats?keys=x"));
        }
    }
}
