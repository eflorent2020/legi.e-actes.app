package fr.alex_app.mcp.judilibre;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import fr.alex_app.mcp.judilibre.JudilibreRateLimiter.Window;
import tools.jackson.databind.ObjectMapper;

/** Le débit et les quotas de l'importeur (docs/JUDILIBRE-importer.md §4, règles 2 à 5), sans réseau ni attente. */
class JudilibreRateLimiterTest {

    static final Instant T0 = Instant.parse("2026-12-24T10:00:00Z");

    static JudilibreSettings settings(long dailyCalls, long dailyBytes, long deltaCalls, long reserve) {
        return new JudilibreSettings(4, 2, dailyCalls, dailyBytes, deltaCalls, reserve, Path.of("/tmp/x"), false, true);
    }

    static JudilibreSettings defaults() {
        return settings(50_000, 50_000_000_000L, 10_000, 200_000);
    }

    @Test
    void lisLEnTeteObserveEtToleresLesAutres() {
        ObjectMapper m = new ObjectMapper();
        assertEquals(List.of(new Window(4356, 999_967), new Window(0, 19)), JudilibreRateLimiter.parse(
                "[{\"window\":4356,\"type\":\"throttle\",\"remaining\":999967},"
                        + "{\"window\":0,\"type\":\"throttle\",\"remaining\":19}]", m));
        assertEquals(3, JudilibreRateLimiter.parse("[{\"window\":1,\"remaining\":1},{\"window\":60,\"remaining\":5},"
                + "{\"window\":86400,\"remaining\":7}]", m).size(), "toutes les fenêtres, pas seulement deux");
        assertTrue(JudilibreRateLimiter.parse("pas du json", m).isEmpty());
        assertTrue(JudilibreRateLimiter.parse(null, m).isEmpty());
    }

    @Test
    void neDepassePasLeDebit() throws Exception {
        TestTime t = new TestTime(T0);
        JudilibreRateLimiter l = new JudilibreRateLimiter(t, t, defaults());
        for (int i = 0; i < 1000; i++) {
            l.beforeCall(Scope.FULL);
            l.afterCall(Scope.FULL, 10, List.of());
        }
        // 1000 appels à 4/s : au moins 999 intervalles de 250 ms
        assertTrue(Duration.between(T0, t.instant()).compareTo(Duration.ofMillis(999 * 250)) >= 0,
                () -> "durée " + Duration.between(T0, t.instant()));
    }

    @Test
    void budgetsSeparesUnePauseDeLImportNeBloquePasLeDelta() throws Exception {
        TestTime t = new TestTime(T0);
        JudilibreRateLimiter l = new JudilibreRateLimiter(t, t, settings(3, 0, 10, 0));
        for (int i = 0; i < 3; i++) {
            l.beforeCall(Scope.FULL);
            l.afterCall(Scope.FULL, 1, List.of());
        }
        QuotaPauseException e = assertThrows(QuotaPauseException.class, () -> l.beforeCall(Scope.FULL));
        assertEquals("daily_calls", e.reason());
        assertFalse(e.shared(), "budget propre : ne concerne que l'import complet");
        assertEquals(Instant.parse("2026-12-25T00:00:00Z"), e.until(), "jusqu'à minuit UTC");
        l.beforeCall(Scope.DELTA); // le delta passe
        t.advance(Duration.ofDays(1));
        l.beforeCall(Scope.FULL); // nouveau jour : budget remis à zéro
    }

    @Test
    void budgetEnOctetsDeLImportComplet() throws Exception {
        TestTime t = new TestTime(T0);
        JudilibreRateLimiter l = new JudilibreRateLimiter(t, t, settings(100, 1000, 100, 0));
        l.beforeCall(Scope.FULL);
        l.afterCall(Scope.FULL, 1000, List.of());
        assertEquals("daily_bytes", assertThrows(QuotaPauseException.class, () -> l.beforeCall(Scope.FULL)).reason());
        l.beforeCall(Scope.DELTA); // pas de borne en volume pour le delta
    }

    @Test
    void importDeTrenteSeptGoSansPauseAvecLesDefauts() throws Exception {
        TestTime t = new TestTime(T0);
        JudilibreRateLimiter l = new JudilibreRateLimiter(t, t, defaults());
        for (int i = 0; i < 2500; i++) { // ≈ 2 500 appels, ≈ 37 Go
            l.beforeCall(Scope.FULL);
            l.afterCall(Scope.FULL, 14_800_000, List.of(new Window(50_000, 990_000 - i), new Window(0, 19)));
        }
        assertEquals(2500, l.calls(Scope.FULL));
    }

    @Test
    void laReserveNArreteQueLImportComplet() throws Exception {
        TestTime t = new TestTime(T0);
        JudilibreRateLimiter l = new JudilibreRateLimiter(t, t, defaults());
        l.afterCall(Scope.DELTA, 1, List.of(new Window(3600, 150_000), new Window(0, 19)));
        QuotaPauseException e = assertThrows(QuotaPauseException.class, () -> l.beforeCall(Scope.FULL));
        assertEquals("reserve", e.reason());
        assertFalse(e.shared());
        assertEquals(T0.plusSeconds(3600), e.until());
        l.beforeCall(Scope.DELTA);
    }

    @Test
    void fenetreEpuiseePauseCommune() {
        TestTime t = new TestTime(T0);
        JudilibreRateLimiter l = new JudilibreRateLimiter(t, t, defaults());
        l.afterCall(Scope.DELTA, 1, List.of(new Window(600, 0)));
        QuotaPauseException e = assertThrows(QuotaPauseException.class, () -> l.beforeCall(Scope.DELTA));
        assertTrue(e.shared());
        assertEquals(T0.plusSeconds(600), e.until());
    }

    @Test
    void fenetreCourtePresqueEpuiseeAttend() throws Exception {
        TestTime t = new TestTime(T0);
        JudilibreRateLimiter l = new JudilibreRateLimiter(t, t, defaults());
        l.afterCall(Scope.FULL, 1, List.of(new Window(0, 3)));
        l.beforeCall(Scope.FULL);
        assertTrue(t.sleeps.getFirst().compareTo(Duration.ofSeconds(1)) >= 0, () -> "attente " + t.sleeps);
        t.sleeps.clear();
        l.afterCall(Scope.FULL, 1, List.of(new Window(0, 19)));
        l.beforeCall(Scope.FULL);
        assertTrue(t.sleeps.stream().allMatch(d -> d.compareTo(Duration.ofSeconds(1)) < 0), "marge suffisante");
    }

    @Test
    void reprendLaConsommationDuJour() {
        TestTime t = new TestTime(T0);
        JudilibreRateLimiter l = new JudilibreRateLimiter(t, t, settings(10, 0, 10, 0));
        l.restore(Scope.FULL, java.time.LocalDate.of(2026, 12, 24), 10, 0);
        assertThrows(QuotaPauseException.class, () -> l.beforeCall(Scope.FULL));
        l.restore(Scope.DELTA, java.time.LocalDate.of(2026, 12, 23), 10, 0); // la veille : ignorée
        assertEquals(0, l.calls(Scope.DELTA));
    }
}
