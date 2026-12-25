package fr.alex_app.mcp.judilibre;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Le temps des tests JUDILIBRE : une horloge que le test avance, et une attente qui ne dort pas mais avance
 * l'horloge et retient chaque attente (les reprises 5, 30, 120 s se vérifient sans attendre).
 */
final class TestTime extends Clock implements JudilibreRateLimiter.Sleeper {

    private final AtomicReference<Instant> now;
    final List<Duration> sleeps = new CopyOnWriteArrayList<>();

    TestTime(Instant start) {
        this.now = new AtomicReference<>(start);
    }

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

    @Override
    public void sleep(Duration d) {
        sleeps.add(d);
        advance(d);
    }
}
