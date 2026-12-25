package fr.alex_app.mcp.judilibre.local;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The shadow comparison (docs/JUDILIBRE-importer.md §11): ids only, outcomes, and the rule that matters — the
 * excluded outcomes (live error, live rejection, stale copy, pending sync) never move a rate nor the verdict.
 */
class ShadowComparatorTest {

    static final JsonMapper M = JsonMapper.builder().build();

    /** A copy holding {@code held}, answering /search with {@code answer}. */
    static final class FakeLocal implements ShadowComparator.Local {
        final Set<String> held = new HashSet<>();
        List<String> answer = List.of();
        long total;
        volatile boolean fail;
        volatile CountDownLatch block;

        @Override
        public LocalJudilibreSource.Ids searchIds(Map<String, ?> query) throws Exception {
            if (block != null) {
                block.await(30, TimeUnit.SECONDS);
            }
            if (fail) {
                throw new java.io.IOException("ES down");
            }
            return new LocalJudilibreSource.Ids(answer, total, "texte");
        }

        @Override
        public Set<String> present(List<String> ids) {
            Set<String> out = new HashSet<>(ids);
            out.retainAll(held);
            return out;
        }

        @Override
        public String updateDate(String id) {
            if (fail) {
                throw new IllegalStateException("PG down");
            }
            return held.contains(id) ? "2026-12-01" : null;
        }
    }

    static final class FakeFreshness implements ShadowComparator.Freshness {
        Instant last = Instant.parse("2026-12-23T23:50:00Z");
        boolean stale;

        @Override
        public Instant lastSync() {
            return last;
        }

        @Override
        public boolean stale() {
            return stale;
        }
    }

    FakeLocal local = new FakeLocal();
    FakeFreshness fresh = new FakeFreshness();
    ShadowComparator shadow = new ShadowComparator(local, fresh, null, M, Clock.systemUTC(), 2, 1000);

    static JsonNode page(long total, String... ids) {
        ObjectNode p = M.createObjectNode();
        p.put("total", total);
        var r = p.putArray("results");
        for (String id : ids) {
            r.addObject().put("id", id);
        }
        return p;
    }

    static Map<String, Object> search(String query) {
        Map<String, Object> q = new HashMap<>();
        q.put("query", query);
        return q;
    }

    ShadowCounters counters(String category) {
        return shadow.snapshot().get(new ShadowCounters.Key(LocalDate.now(ZoneOffset.UTC), SearchTranslation.VERSION, category));
    }

    Map<String, Object> verdict() {
        Map<String, ShadowReport.Sums> sums = new HashMap<>();
        shadow.snapshot().forEach((k, c) -> sums.put(k.category(), new ShadowReport.Sums(c.requests, c.compared, c.dropped,
                c.liveErrors, c.liveErrorsLocalOk, c.liveRejected, c.localStale, c.pendingSync, c.liveIds, c.notSynced,
                c.localErrors, c.overlapSum, c.firstEqual, c.totalEqual, c.found)));
        Map<String, Object> v = ShadowReport.verdict(sums, "shadow", null, 1);
        Map<String, Object> rates = new HashMap<>();
        rates.put("valide", v.get("valide"));
        rates.put("global", v.get("global"));
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> cats = (Map<String, Map<String, Object>>) v.get("categories");
        cats.forEach((k, c) -> rates.put(k, List.of(String.valueOf(c.get("valeur")), String.valueOf(c.get("compared")))));
        return rates;
    }

    @Test
    void rechercheCompareeParIdsSeulement() throws Exception {
        local.held.addAll(List.of("a", "b", "c", "d"));
        local.answer = List.of("a", "c", "x");
        local.total = 1000;
        shadow.submit("/search", search("bail"), 200, () -> page(1000, "a", "b", "c", "d", "z"));
        shadow.drain();

        ShadowCounters c = counters("texte");
        assertThat(c.compared).isEqualTo(1);
        assertThat(c.liveIds).isEqualTo(5);
        assertThat(c.notSynced).as("z is not in the copy").isEqualTo(1);
        assertThat(c.overlapSum).as("a, c of the four held").isEqualTo(0.5);
        assertThat(c.firstEqual).isEqualTo(1);
        assertThat(c.totalEqual).isEqualTo(1);
    }

    @Test
    void decisionPresenteAbsenteOuPublieeDepuisLaSynchro() throws Exception {
        local.held.add("d1");
        shadow.submit("/decision", Map.of("id", "d1"), 200, () -> M.readTree("{\"id\":\"d1\",\"update_date\":\"2026-11-01\"}"));
        shadow.submit("/decision", Map.of("id", "d2"), 200, () -> M.readTree("{\"id\":\"d2\",\"update_date\":\"2026-12-24\"}"));
        shadow.submit("/decision", Map.of("id", "d3"), 200, () -> M.readTree("{\"id\":\"d3\",\"update_date\":\"2026-10-01\"}"));
        shadow.drain();

        ShadowCounters c = counters("decision");
        assertThat(c.requests).isEqualTo(3);
        assertThat(c.compared).as("d1 found, d3 missing; d2 is newer than the last sync").isEqualTo(2);
        assertThat(c.found).isEqualTo(1);
        assertThat(c.pendingSync).isEqualTo(1);
    }

    @Test
    void lesIssuesExcluesNeChangentNiLesTauxNiLeVerdict() throws Exception {
        local.held.addAll(List.of("a", "b"));
        local.answer = List.of("a");
        local.total = 2;
        for (int i = 0; i < 3; i++) {
            shadow.submit("/search", search("bail"), 200, () -> page(2, "a", "b"));
        }
        shadow.drain();
        Map<String, Object> before = verdict();

        shadow.submit("/search", search("bail"), 503, () -> null);      // live down, local answers
        shadow.submit("/search", search("bail"), 0, () -> null);        // timeout
        shadow.submit("/search", search("bail"), 429, () -> null);      // quota
        shadow.submit("/search", search("bail"), 200, () -> {
            throw new IllegalStateException("unreadable");
        });
        shadow.submit("/search", search("bail"), 400, () -> null);      // rejected by the live API
        shadow.drain();   // before the copy goes stale: the comparisons above must not see it
        fresh.stale = true;
        shadow.submit("/search", search("bail"), 200, () -> page(2, "a", "b"));
        shadow.drain();   // freshness is read on the comparison thread
        fresh.stale = false;

        ShadowCounters c = counters("texte");
        assertThat(c.compared).isEqualTo(3);
        assertThat(c.liveErrors).isEqualTo(4);
        assertThat(c.liveErrorsLocalOk).as("the copy answered while the live API failed").isEqualTo(4);
        assertThat(c.liveRejected).isEqualTo(1);
        assertThat(c.localStale).isEqualTo(1);
        assertThat(verdict()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 42, 2026})
    void proprieteAjouterDesIssuesExcluesNeChangeRien(long seed) throws Exception {
        Random rnd = new Random(seed);
        local.held.addAll(List.of("a", "b", "c", "d", "e"));
        List<Runnable> compared = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            List<String> live = rnd.ints(rnd.nextInt(5), 0, 6).mapToObj(n -> "abcdef".substring(n, n + 1)).distinct().toList();
            String q = rnd.nextBoolean() ? "bail" : "21-14.567";
            compared.add(() -> shadow.submit("/search", search(q), 200, () -> page(live.size(), live.toArray(String[]::new))));
            String d = "abcdez".substring(rnd.nextInt(6)).substring(0, 1);
            compared.add(() -> shadow.submit("/decision", Map.of("id", d), 200,
                    () -> M.readTree("{\"update_date\":\"2026-01-01\"}")));
        }
        local.answer = List.of("a", "b");
        local.total = 2;
        compared.forEach(Runnable::run);
        shadow.drain();
        Map<String, Object> before = verdict();

        int[] statuses = {0, 400, 404, 429, 500, 502, 503, 504};
        for (int i = 0; i < 50; i++) {
            int status = statuses[rnd.nextInt(statuses.length)];
            boolean decision = rnd.nextBoolean();
            shadow.submit(decision ? "/decision" : "/search", decision ? Map.of("id", "a") : search("bail"), status, () -> null);
        }
        fresh.stale = true;
        compared.forEach(Runnable::run);   // the same requests again, on a stale copy: excluded
        shadow.drain();
        fresh.stale = false;

        assertThat(verdict()).isEqualTo(before);
    }

    @Test
    void erreurLocaleCompteContreLaCopie() throws Exception {
        local.fail = true;
        shadow.submit("/search", search("bail"), 200, () -> page(1, "a"));
        shadow.drain();
        assertThat(counters("texte").localErrors).isEqualTo(1);
        assertThat(counters("texte").compared).isZero();
    }

    @Test
    void comparateurBloqueOuFilePleineNeRalentitPasLaRequete() throws Exception {
        ShadowComparator small = new ShadowComparator(local, fresh, null, M, Clock.systemUTC(), 1, 2);
        local.block = new CountDownLatch(1);   // ES « takes 10 s »
        long worst = 0;
        for (int i = 0; i < 50; i++) {
            long t = System.nanoTime();
            small.submit("/search", search("bail"), 200, () -> page(1, "a"));
            worst = Math.max(worst, System.nanoTime() - t);
        }
        assertThat(TimeUnit.NANOSECONDS.toMillis(worst)).as("submit never waits").isLessThan(50);
        ShadowCounters c = small.snapshot().values().iterator().next();
        assertThat(c.dropped).as("1 running + 2 queued, the rest dropped").isEqualTo(47);
        local.block.countDown();
        small.close();
    }

    @Test
    void aDixRequetesParSecondeRienNEstAbandonne() throws Exception {
        local.held.add("a");
        local.answer = List.of("a");
        long[] submit = new long[100];
        for (int i = 0; i < submit.length; i++) {
            long t = System.nanoTime();
            shadow.submit("/search", search("bail"), 200, () -> page(1, "a"));
            submit[i] = System.nanoTime() - t;
            Thread.sleep(100);
        }
        shadow.drain();
        java.util.Arrays.sort(submit);
        assertThat(TimeUnit.NANOSECONDS.toMicros(submit[94])).as("p95 of the time added to a request").isLessThan(5_000);
        assertThat(counters("texte").dropped).isZero();
        assertThat(counters("texte").compared).isEqualTo(100);
    }

    @Test
    void autresPointsDEntreeNonCompares() throws Exception {
        shadow.submit("/taxonomy", Map.of(), 200, () -> M.readTree("{}"));
        shadow.submit("/stats", Map.of(), 200, () -> M.readTree("{}"));
        shadow.drain();
        assertThat(shadow.snapshot()).isEmpty();
    }

    @Test
    void recouvrement() {
        assertThat(ShadowComparator.overlap(List.of(), List.of())).isEqualTo(1);
        assertThat(ShadowComparator.overlap(List.of(), List.of("a"))).isZero();
        assertThat(ShadowComparator.overlap(List.of("a", "b"), List.of("b", "c"))).isEqualTo(0.5);
    }
}
