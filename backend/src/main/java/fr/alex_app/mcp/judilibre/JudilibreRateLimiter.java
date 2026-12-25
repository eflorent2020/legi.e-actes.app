package fr.alex_app.mcp.judilibre;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Le débit et les quotas de l'importeur JUDILIBRE (docs/JUDILIBRE-importer.md §4, règles 2 à 5) :
 * <ul>
 * <li>seau à jetons partagé par tout le processus : au plus {@code rps} appels par seconde ;</li>
 * <li>budgets propres par commande (appels, octets), par jour UTC ;</li>
 * <li>fenêtres annoncées par l'en-tête {@code x-rate-limit}, quel que soit leur nombre : fenêtre courte
 *     presque épuisée → attente ; fenêtre longue sous la réserve → pause de l'import complet (pas du delta) ;
 *     fenêtre épuisée → pause des deux.</li>
 * </ul>
 * Aucune valeur de PISTE n'est codée en dur : seules comptent celles que l'en-tête annonce.
 */
public final class JudilibreRateLimiter {

    /** Une fenêtre de {@code x-rate-limit} : secondes restantes avant sa remise à zéro, appels restants. */
    public record Window(long seconds, long remaining) {
    }

    /** Attente (injectable : les tests ne dorment pas). */
    public interface Sleeper {
        void sleep(Duration d) throws InterruptedException;
    }

    /** Au-delà, une fenêtre est « longue » : on ne l'attend pas, on se met en pause. */
    static final long SHORT_WINDOW_SECONDS = 120;
    /** Fenêtre courte : marge laissée au proxy dans la même fenêtre. */
    static final long SHORT_WINDOW_MARGIN = 5;

    private final Clock clock;
    private final Sleeper sleeper;
    private final JudilibreSettings settings;
    private final Duration interval;
    private final Map<Scope, long[]> usage = new EnumMap<>(Scope.class); // {calls, bytes} du jour courant
    private LocalDate day;
    private Instant nextSlot;
    private List<Window> windows = List.of();
    private Instant windowsAt;

    public JudilibreRateLimiter(Clock clock, Sleeper sleeper, JudilibreSettings settings) {
        this.clock = clock;
        this.sleeper = sleeper;
        this.settings = settings;
        this.interval = Duration.ofNanos((long) (1_000_000_000L / settings.rps()));
        this.nextSlot = clock.instant();
        this.day = today();
        for (Scope s : Scope.values()) {
            usage.put(s, new long[2]);
        }
    }

    /** Reprend la consommation du jour déjà enregistrée (alex_mcp_judilibre.quota_usage), au démarrage. */
    public synchronized void restore(Scope scope, LocalDate onDay, long calls, long bytes) {
        if (onDay.equals(today())) {
            rollOver();
            usage.get(scope)[0] = calls;
            usage.get(scope)[1] = bytes;
        }
    }

    /**
     * Avant chaque appel : vérifie budgets et fenêtres, puis attend son tour dans le seau à jetons.
     *
     * @throws QuotaPauseException quand la commande doit se mettre en pause
     */
    public void beforeCall(Scope scope) throws InterruptedException {
        Duration wait = check(scope);
        if (!wait.isZero()) {
            sleeper.sleep(wait);
            synchronized (this) {
                windows = List.of(); // fenêtre courte écoulée : on attend le prochain en-tête
            }
        }
        Duration slot = takeSlot();
        if (!slot.isZero()) {
            sleeper.sleep(slot);
        }
    }

    /** Après chaque réponse : compte l'appel et les octets, retient les fenêtres annoncées. */
    public synchronized void afterCall(Scope scope, long bytes, List<Window> announced) {
        rollOver();
        long[] u = usage.get(scope);
        u[0]++;
        u[1] += bytes;
        if (announced != null && !announced.isEmpty()) {
            windows = List.copyOf(announced);
            windowsAt = clock.instant();
        }
    }

    public synchronized long calls(Scope scope) {
        rollOver();
        return usage.get(scope)[0];
    }

    public synchronized long bytes(Scope scope) {
        rollOver();
        return usage.get(scope)[1];
    }

    /** Pure (hors seau à jetons) : attente à faire, ou pause levée. */
    synchronized Duration check(Scope scope) {
        rollOver();
        long[] u = usage.get(scope);
        if (u[0] >= settings.dailyCalls(scope)) {
            throw new QuotaPauseException(scope, nextMidnightUtc(), "daily_calls", false);
        }
        long maxBytes = settings.dailyBytes(scope);
        if (maxBytes > 0 && u[1] >= maxBytes) {
            throw new QuotaPauseException(scope, nextMidnightUtc(), "daily_bytes", false);
        }
        Duration wait = Duration.ZERO;
        for (Window w : windows) {
            Instant end = windowsAt.plusSeconds(Math.max(w.seconds(), 1));
            if (!clock.instant().isBefore(end)) {
                continue; // fenêtre déjà remise à zéro
            }
            if (w.seconds() <= SHORT_WINDOW_SECONDS) {
                if (w.remaining() <= SHORT_WINDOW_MARGIN) {
                    Duration d = Duration.between(clock.instant(), end).plusSeconds(1);
                    wait = d.compareTo(wait) > 0 ? d : wait;
                }
            } else if (w.remaining() <= 0) {
                throw new QuotaPauseException(scope, end, "window_exhausted", true);
            } else if (scope == Scope.FULL && w.remaining() < settings.reserve()) {
                throw new QuotaPauseException(scope, end, "reserve", false);
            }
        }
        return wait;
    }

    private synchronized Duration takeSlot() {
        Instant now = clock.instant();
        Instant slot = nextSlot.isAfter(now) ? nextSlot : now;
        nextSlot = slot.plus(interval);
        return Duration.between(now, slot);
    }

    private void rollOver() {
        LocalDate d = today();
        if (!d.equals(day)) {
            day = d;
            usage.values().forEach(u -> {
                u[0] = 0;
                u[1] = 0;
            });
        }
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private Instant nextMidnightUtc() {
        return today().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    /**
     * Lit l'en-tête {@code x-rate-limit} (un tableau JSON de {@code {"window", "type", "remaining"}}). Illisible
     * ou absent : aucune fenêtre (on garde alors la dernière connue).
     */
    public static List<Window> parse(String header, ObjectMapper mapper) {
        if (header == null || header.isBlank()) {
            return List.of();
        }
        List<Window> out = new ArrayList<>();
        try {
            JsonNode doc = mapper.readTree(header);
            for (JsonNode w : doc) {
                if (w.has("window") && w.has("remaining")) {
                    out.add(new Window(w.path("window").asLong(0), w.path("remaining").asLong(0)));
                }
            }
        } catch (RuntimeException e) {
            return List.of();
        }
        return out;
    }
}
