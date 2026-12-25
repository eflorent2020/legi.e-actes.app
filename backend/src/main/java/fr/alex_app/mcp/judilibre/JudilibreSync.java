package fr.alex_app.mcp.judilibre;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fr.alex_app.mcp.judilibre.JudilibreStore.HistoryOp;
import fr.alex_app.mcp.judilibre.JudilibreStore.Run;
import fr.alex_app.mcp.judilibre.JudilibreStore.Slice;
import tools.jackson.databind.JsonNode;

/**
 * Les commandes JUDILIBRE de l'importeur (docs/JUDILIBRE-importer.md §9 et §10) : import complet par tranches,
 * delta par /transactionalhistory (avec repli par /scan), contrôle par /stats, rejeu des archives, purge.
 * Toutes reprennent après un arrêt depuis leur point de reprise en base ; une pause quota est un arrêt propre.
 */
public class JudilibreSync {

    private static final Logger log = LoggerFactory.getLogger(JudilibreSync.class);

    /** Ordre de traitement : les décisions les plus utiles d'abord. */
    public static final List<String> JURISDICTIONS = List.of("cc", "ca", "tj", "tcom", "cph");
    /** Au-delà, une année est découpée par mois. */
    static final int MONTHLY_ABOVE = 50_000;
    static final int BATCH_SIZE = 1000;
    static final LocalDate EDGE_START = LocalDate.of(1, 1, 1);
    static final LocalDate FIRST_YEAR = LocalDate.of(1950, 1, 1);
    static final LocalDate EDGE_END = LocalDate.of(9999, 12, 31);
    /** Au-delà, l'historique n'est plus réputé remonter assez loin : repli par /scan date_type=update. */
    static final Duration HISTORY_HORIZON = Duration.ofDays(7);
    static final Duration ARCHIVE_DELTA_RETENTION = Duration.ofDays(90);
    static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final int DELTA_CHUNK = 200;

    /** L'issue d'une commande : DONE et SKIPPED sortent en 0, PAUSED et INCOMPLETE en 75 (reprise plus tard). */
    public enum Outcome {
        DONE, SKIPPED, PAUSED, INCOMPLETE;

        public int exitCode() {
            return this == DONE || this == SKIPPED ? 0 : 75;
        }
    }

    private final JudilibreClient client;
    private final JudilibreStore store;
    private final NdjsonArchive archive;
    private final JudilibreSettings settings;
    private final Clock clock;
    private final BooleanSupplier yieldRequested;

    /**
     * @param yieldRequested vrai quand une autre commande attend le verrou : l'import complet s'arrête entre
     *                       deux tranches pour lui laisser la place (le sync nocturne est prioritaire)
     */
    public JudilibreSync(JudilibreClient client, JudilibreStore store, NdjsonArchive archive,
            JudilibreSettings settings, Clock clock, BooleanSupplier yieldRequested) {
        this.client = client;
        this.store = store;
        this.archive = archive;
        this.settings = settings;
        this.clock = clock;
        this.yieldRequested = yieldRequested;
    }

    // ------------------------------------------------------------------ import complet

    /**
     * L'import complet : reprend le passage non terminé, ou en crée un (sauf {@code resumeOnly}, pour le timer
     * de reprise, qui ne démarre jamais un import).
     */
    public Outcome full(List<String> jurisdictions, boolean resumeOnly) throws InterruptedException {
        if (paused(Scope.FULL)) {
            return Outcome.PAUSED;
        }
        var open = store.unfinished("FULL");
        if (open.isEmpty() && resumeOnly) {
            log.info("JUDILIBRE : aucun import complet à reprendre");
            return Outcome.SKIPPED;
        }
        Run run = open.orElseGet(() -> store.run(store.createRun("FULL")).orElseThrow());
        List<String> juris = jurisdictions.isEmpty() ? JURISDICTIONS : jurisdictions;
        store.setRunStatus(run.id(), "RUNNING", null);
        log.info("JUDILIBRE : import complet, passage {} ({})", run.id(), open.isPresent() ? "reprise" : "nouveau");
        try {
            if (store.slices(run.id()).isEmpty()) {
                refreshTaxonomy(Scope.FULL);
                store.insertSlices(plan(run.id(), juris));
            }
            Outcome o = processSlices(run, Scope.FULL, "full");
            if (o != Outcome.DONE) {
                return finishIncomplete(run, o);
            }
            if (addNoDateSlices(run, juris)) {
                o = processSlices(run, Scope.FULL, "full");
                if (o != Outcome.DONE) {
                    return finishIncomplete(run, o);
                }
            }
            for (String j : juris) {
                List<String> swept = store.sweep(run.id(), run.startedAt(), j, null, null);
                swept.forEach(archive::markDeleted);
                if (!swept.isEmpty()) {
                    log.info("JUDILIBRE : {} décision(s) {} disparue(s) de JUDILIBRE supprimée(s)", swept.size(), j);
                    store.addRunCounts(run.id(), 0, 0, swept.size());
                }
            }
            store.setRunStatus(run.id(), "DONE", null);
            store.fullDone(run.id());
            store.initHistoryDate(run.startedAt());
            log.info("JUDILIBRE : import complet {} terminé, {} décisions", run.id(), store.decisions());
            retain(run.id());
            try {
                check(Scope.FULL, juris); // seulement les juridictions importées
            } catch (QuotaPauseException e) {
                paused(e, -1); // l'import reste DONE : seul le contrôle attendra
            }
            return Outcome.DONE;
        } catch (QuotaPauseException e) {
            return paused(e, run.id());
        }
    }

    private Outcome finishIncomplete(Run run, Outcome o) {
        if (o == Outcome.PAUSED) {
            return o; // déjà enregistrée par paused()
        }
        Map<String, Integer> counts = store.sliceCounts(run.id());
        store.setRunStatus(run.id(), counts.getOrDefault("FAILED", 0) > 0 ? "FAILED" : "PAUSED",
                "tranches : " + counts);
        log.warn("JUDILIBRE : passage {} incomplet ({}), reprise au prochain passage", run.id(), counts);
        return Outcome.INCOMPLETE;
    }

    /** Les tranches d'un import complet : par année (par mois au-delà de 50 000), plus les deux tranches de bord. */
    List<Slice> plan(long runId, List<String> juris) throws InterruptedException {
        List<Slice> out = new ArrayList<>();
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        for (String j : juris) {
            Map<Integer, Integer> years = remoteYears(Scope.FULL, j);
            Set<Integer> all = new TreeSet<>(years.keySet());
            all.add(today.getYear());
            for (int y : all) {
                if (y < FIRST_YEAR.getYear() || y > today.getYear()) {
                    continue;
                }
                if (years.getOrDefault(y, 0) > MONTHLY_ABOVE) {
                    for (int m = 1; m <= 12; m++) {
                        LocalDate s = LocalDate.of(y, m, 1);
                        out.add(slice(runId, j, "creation", s, s.plusMonths(1).minusDays(1)));
                    }
                } else {
                    out.add(slice(runId, j, "creation", LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31)));
                }
            }
            out.add(slice(runId, j, "creation", EDGE_START, FIRST_YEAR.minusDays(1)));
            out.add(slice(runId, j, "creation", LocalDate.of(today.getYear() + 1, 1, 1), EDGE_END));
        }
        return out;
    }

    /**
     * Décisions sans date : invisibles pour les filtres de date. Si /stats annonce plus que la somme des tranches
     * d'une juridiction, une tranche « nodate » (scan sans filtre de date) est ajoutée, une seule fois.
     */
    private boolean addNoDateSlices(Run run, List<String> juris) throws InterruptedException {
        Map<String, Integer> received = new HashMap<>();
        Set<String> hasNoDate = new TreeSet<>();
        for (Slice s : store.slices(run.id())) {
            received.merge(s.jurisdiction(), s.received(), Integer::sum);
            if ("nodate".equals(s.mode())) {
                hasNoDate.add(s.jurisdiction());
            }
        }
        List<Slice> add = new ArrayList<>();
        for (String j : juris) {
            int total = remoteTotal(Scope.FULL, j);
            if (!hasNoDate.contains(j) && total > received.getOrDefault(j, 0)) {
                log.info("JUDILIBRE : {} annonce {} décisions, {} reçues par date : scan sans filtre de date", j,
                        total, received.getOrDefault(j, 0));
                add.add(slice(run.id(), j, "nodate", EDGE_START, EDGE_END));
            }
        }
        store.insertSlices(add);
        return !add.isEmpty();
    }

    private static Slice slice(long runId, String j, String mode, LocalDate from, LocalDate to) {
        return new Slice(runId, j, mode, from, to, "PENDING", null, null, 0);
    }

    /** Traite les tranches non terminées, {@code concurrency} à la fois ; DONE si toutes le sont. */
    Outcome processSlices(Run run, Scope scope, String kind) throws InterruptedException {
        List<Slice> todo = store.slices(run.id()).stream().filter(s -> !"DONE".equals(s.status()))
                .sorted(Comparator.comparingInt((Slice s) -> JURISDICTIONS.indexOf(s.jurisdiction()))
                        .thenComparing(Slice::dateStart, Comparator.reverseOrder()))
                .toList();
        AtomicReference<QuotaPauseException> pause = new AtomicReference<>();
        AtomicInteger yielded = new AtomicInteger();
        try (ExecutorService pool = Executors.newFixedThreadPool(settings.concurrency())) {
            List<Future<?>> futures = new ArrayList<>();
            for (Slice s : todo) {
                futures.add(pool.submit(() -> {
                    if (pause.get() != null) {
                        return null;
                    }
                    if (scope == Scope.FULL && yieldRequested.getAsBoolean()) {
                        yielded.incrementAndGet();
                        return null;
                    }
                    try {
                        processSlice(run, s, scope, kind, pause);
                    } catch (QuotaPauseException e) {
                        pause.compareAndSet(null, e);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (RuntimeException e) {
                        log.warn("JUDILIBRE : tranche {} en échec : {}", s.label(), e.toString());
                        store.setSliceStatus(s, "FAILED", e.toString());
                    }
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (java.util.concurrent.ExecutionException e) {
                    throw new IllegalStateException(e.getCause());
                }
            }
        }
        if (pause.get() != null) {
            throw pause.get();
        }
        if (yielded.get() > 0) {
            log.info("JUDILIBRE : une autre commande attend le verrou, arrêt entre deux tranches");
        }
        boolean allDone = store.slices(run.id()).stream().allMatch(s -> "DONE".equals(s.status()));
        return allDone ? Outcome.DONE : Outcome.INCOMPLETE;
    }

    private void processSlice(Run run, Slice slice, Scope scope, String kind,
            AtomicReference<QuotaPauseException> pause) throws InterruptedException {
        String query = slice.nextBatch() != null ? slice.nextBatch() : firstQuery(slice);
        int n = slice.received() / BATCH_SIZE;
        String group = slice.jurisdiction() + "-" + slice.mode() + "-" + slice.dateStart();
        while (pause.get() == null) {
            JudilibreClient.ScanBatch batch = client.scan(scope, query);
            List<DecisionRow> rows = rows(batch.results());
            if (!batch.results().isEmpty()) {
                archive.write(run.id(), kind, group, n++, batch.fetchedAt(), batch.results());
            }
            boolean last = batch.results().isEmpty() || batch.nextBatch() == null;
            int written = store.applyBatch(rows, batch.fetchedAt(), run.id(), slice, last ? null : batch.nextBatch(),
                    batch.total());
            store.addRunCounts(run.id(), written, 0, 0);
            store.addRunUsage(run.id(), 1, batch.bytes());
            if (last) {
                Slice done = store.slices(run.id()).stream().filter(s -> same(s, slice)).findFirst().orElseThrow();
                if (done.expected() != null && done.received() < done.expected()) {
                    store.setSliceStatus(slice, "FAILED", "reçu " + done.received() + " < annoncé "
                            + done.expected() + " : tranche à refaire");
                } else {
                    store.setSliceStatus(slice, "DONE", null);
                }
                return;
            }
            query = batch.nextBatch();
        }
    }

    private static boolean same(Slice a, Slice b) {
        return a.jurisdiction().equals(b.jurisdiction()) && a.mode().equals(b.mode())
                && a.dateStart().equals(b.dateStart());
    }

    static String firstQuery(Slice s) {
        StringBuilder q = new StringBuilder("jurisdiction=").append(s.jurisdiction())
                .append("&order=asc&batch_size=").append(BATCH_SIZE);
        if (!"nodate".equals(s.mode())) {
            q.append("&date_type=").append(s.mode()).append("&date_start=").append(s.dateStart())
                    .append("&date_end=").append(s.dateEnd());
        }
        return q.toString();
    }

    private static List<DecisionRow> rows(List<JsonNode> results) {
        List<DecisionRow> rows = new ArrayList<>(results.size());
        for (JsonNode d : results) {
            try {
                rows.add(DecisionRow.of(d));
            } catch (RuntimeException e) {
                log.warn("JUDILIBRE : décision illisible ignorée ({})", e.getMessage());
            }
        }
        return rows;
    }

    // ------------------------------------------------------------------ delta

    /** Le delta quotidien (dans sync) ; le contrôle hebdomadaire le dimanche. */
    public Outcome delta() throws InterruptedException {
        if (paused(Scope.DELTA)) {
            return Outcome.PAUSED;
        }
        JudilibreStore.SyncState state = store.state();
        if (state.historyDate() == null) {
            log.info("JUDILIBRE : pas encore d'import complet terminé, delta sauté");
            return Outcome.SKIPPED;
        }
        long runId = store.createRun("DELTA");
        Run run = store.run(runId).orElseThrow();
        try {
            Instant lastOk = state.lastDeltaOkAt() != null ? state.lastDeltaOkAt() : state.historyDate();
            boolean fallback = lastOk.isBefore(clock.instant().minus(HISTORY_HORIZON));
            if (!fallback) {
                try {
                    fetchHistory(state.historyDate());
                } catch (IllegalStateException e) {
                    log.warn("JUDILIBRE : historique refusé ({}), repli par /scan date_type=update", e.getMessage());
                    fallback = true;
                }
            }
            if (fallback) {
                Outcome o = fallbackScan(run, lastOk);
                if (o != Outcome.DONE) {
                    return finishIncomplete(run, o);
                }
            } else {
                applyPending(runId);
            }
            store.deltaOk(clock.instant());
            if (checkDue()) {
                check(Scope.DELTA);
                purge();
            }
            store.setRunStatus(runId, "DONE", null);
            return Outcome.DONE;
        } catch (QuotaPauseException e) {
            return paused(e, runId);
        }
    }

    private void fetchHistory(Instant since) throws InterruptedException {
        String query = "date=" + enc(since.minusSeconds(1).toString()) + "&page_size=500";
        int total = 0;
        while (query != null) {
            JsonNode page = client.get(Scope.DELTA, "/transactionalhistory?" + query).orElseThrow(
                    () -> new IllegalStateException("/transactionalhistory : 404"));
            List<HistoryOp> ops = new ArrayList<>();
            for (JsonNode t : page.path("transactions")) {
                Instant at = DecisionRow.instant(t.path("date").asString(""));
                String action = t.path("action").asString("");
                if (at != null && Set.of("created", "updated", "deleted").contains(action)) {
                    ops.add(new HistoryOp(t.path("id").asString(""), action, at));
                }
            }
            store.insertHistory(ops);
            total += ops.size();
            String next = page.path("next_page").asString("");
            query = ops.isEmpty() || next.isBlank() ? null : next;
        }
        log.info("JUDILIBRE : {} opération(s) d'historique depuis {}", total, since);
    }

    private void applyPending(long runId) throws InterruptedException {
        List<HistoryOp> ops = store.pendingOps();
        int n = 0;
        for (int i = 0; i < ops.size(); i += DELTA_CHUNK) {
            List<HistoryOp> chunk = ops.subList(i, Math.min(ops.size(), i + DELTA_CHUNK));
            List<JsonNode> fetched = new ArrayList<>();
            int deleted = 0;
            int created = 0;
            int updated = 0;
            Instant fetchedAt = clock.instant();
            for (HistoryOp op : chunk) {
                if ("deleted".equals(op.action())) {
                    deleted += delete(op.id(), op.at());
                    continue;
                }
                var d = client.get(Scope.DELTA, "/decision?id=" + enc(op.id()));
                if (d.isEmpty()) {
                    deleted += delete(op.id(), op.at()); // 404 : vaut suppression
                } else {
                    fetched.add(d.get());
                    if ("created".equals(op.action())) {
                        created++;
                    } else {
                        updated++;
                    }
                }
            }
            if (!fetched.isEmpty()) {
                archive.write(runId, "delta", "decisions", n++, fetchedAt, fetched);
                store.applyBatch(rows(fetched), fetchedAt, null, null, null, null);
            }
            store.addRunCounts(runId, created, updated, deleted);
            Instant upTo = chunk.stream().map(HistoryOp::at).max(Comparator.naturalOrder()).orElseThrow();
            store.markApplied(chunk.stream().map(HistoryOp::id).toList(), upTo);
        }
        log.info("JUDILIBRE : delta, {} opération(s) appliquée(s)", ops.size());
    }

    private int delete(String id, Instant at) {
        boolean existed = store.delete(id, at);
        archive.markDeleted(id);
        return existed ? 1 : 0;
    }

    /** Repli : /scan date_type=update de chaque juridiction depuis le dernier delta réussi. */
    private Outcome fallbackScan(Run run, Instant since) throws InterruptedException {
        LocalDate from = LocalDate.ofInstant(since, ZoneOffset.UTC);
        LocalDate to = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        List<Slice> slices = new ArrayList<>();
        for (String j : JURISDICTIONS) {
            slices.add(slice(run.id(), j, "update", from, to));
        }
        store.insertSlices(slices);
        Outcome o = processSlices(run, Scope.DELTA, "delta");
        if (o == Outcome.DONE) {
            store.setHistoryDate(run.startedAt());
            log.info("JUDILIBRE : repli par /scan terminé ; historique repris au {}", run.startedAt());
        }
        return o;
    }

    // ------------------------------------------------------------------ contrôle

    /** Le contrôle est dû le dimanche (heure de Paris), s'il n'a pas déjà eu lieu ce jour-là. */
    boolean checkDue() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), PARIS);
        if (today.getDayOfWeek() != DayOfWeek.SUNDAY) {
            return false;
        }
        Instant last = store.state().lastCheckAt();
        return last == null || LocalDate.ofInstant(last, PARIS).isBefore(today);
    }

    /**
     * Le contrôle : taxonomie rafraîchie, puis /stats par juridiction × année contre les comptes locaux —
     * égalité stricte pour les années passées, tolérance pour l'année en cours (les opérations non encore
     * synchronisées). Les années hors tolérance sont refaites par tranche (mark-and-sweep limité à la tranche).
     */
    public Outcome check(Scope scope) throws InterruptedException {
        return check(scope, JURISDICTIONS);
    }

    /** Le contrôle limité à des juridictions (fin d'un import complet partiel). */
    public Outcome check(Scope scope, List<String> juris) throws InterruptedException {
        long runId = store.createRun("CHECK");
        try {
            return check(scope, juris, runId);
        } catch (QuotaPauseException e) {
            store.setRunStatus(runId, "PAUSED", e.getMessage());
            throw e;
        } catch (RuntimeException | InterruptedException e) {
            store.setRunStatus(runId, "FAILED", e.toString());
            throw e;
        }
    }

    private Outcome check(Scope scope, List<String> juris, long runId) throws InterruptedException {
        refreshTaxonomy(scope);
        Instant at = clock.instant();
        int tolerance = pendingRemoteOps(scope);
        int year = LocalDate.ofInstant(at, ZoneOffset.UTC).getYear();
        List<Slice> redo = new ArrayList<>();
        for (String j : juris) {
            Map<Integer, Integer> remote = remoteYears(scope, j);
            Map<Integer, Integer> local = store.localCounts(j, settings.countToBeDeleted());
            Set<Integer> years = new TreeSet<>(remote.keySet());
            years.addAll(local.keySet());
            for (int y : years) {
                int r = remote.getOrDefault(y, 0);
                int l = local.getOrDefault(y, 0);
                int tol = y == year ? tolerance : 0;
                store.snapshot(at, j, y, r, l, tol);
                if (y > 0 && Math.abs(r - l) > tol) {
                    log.warn("JUDILIBRE : contrôle {} {} : JUDILIBRE {}, local {} (tolérance {})", j, y, r, l, tol);
                    redo.add(slice(runId, j, "creation", LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31)));
                }
            }
        }
        store.checked(at);
        if (redo.isEmpty()) {
            store.setRunStatus(runId, "DONE", null);
            return Outcome.DONE;
        }
        Run run = store.run(runId).orElseThrow();
        store.insertSlices(redo);
        Outcome o = processSlices(run, scope, "check");
        if (o == Outcome.DONE) {
            for (Slice s : redo) {
                List<String> swept = store.sweep(runId, run.startedAt(), s.jurisdiction(), s.dateStart(), s.dateEnd());
                swept.forEach(archive::markDeleted);
                store.addRunCounts(runId, 0, 0, swept.size());
            }
            store.setRunStatus(runId, "DONE", null);
            return Outcome.DONE;
        }
        return finishIncomplete(run, o);
    }

    /** Opérations publiées par JUDILIBRE depuis la dernière synchro (le « total » d'une page d'historique). */
    private int pendingRemoteOps(Scope scope) throws InterruptedException {
        Instant since = store.state().historyDate();
        if (since == null) {
            return 0;
        }
        return client.get(scope, "/transactionalhistory?date=" + enc(since.toString()) + "&page_size=10")
                .map(p -> p.path("total").asInt(0)).orElse(0);
    }

    private Map<Integer, Integer> remoteYears(Scope scope, String j) throws InterruptedException {
        Map<Integer, Integer> out = new HashMap<>();
        JsonNode stats = client.get(scope, "/stats?jurisdiction=" + j + "&keys=year").orElseThrow();
        for (JsonNode b : stats.path("results").path("aggregated_data")) {
            String y = b.path("key").path("year").asString("");
            try {
                out.merge(Integer.parseInt(y.strip()), b.path("decisions_count").asInt(0), Integer::sum);
            } catch (NumberFormatException e) {
                out.merge(0, b.path("decisions_count").asInt(0), Integer::sum);
            }
        }
        return out;
    }

    private int remoteTotal(Scope scope, String j) throws InterruptedException {
        return client.get(scope, "/stats?jurisdiction=" + j + "&keys=year").orElseThrow().path("results")
                .path("total_decisions").asInt(0);
    }

    /** La taxonomie : la liste des ids, puis chaque id sans contexte et par juridiction. */
    void refreshTaxonomy(Scope scope) throws InterruptedException {
        JsonNode ids = client.get(scope, "/taxonomy").orElseThrow().path("result");
        List<JudilibreStore.Taxon> taxa = new ArrayList<>();
        for (JsonNode idNode : ids) {
            String id = idNode.asString("");
            if (id.isEmpty() || JURISDICTIONS.contains(id) || "all".equals(id)) {
                continue;
            }
            List<String> contexts = new ArrayList<>(List.of(""));
            contexts.addAll(JURISDICTIONS);
            for (String ctx : contexts) {
                String q = "/taxonomy?id=" + enc(id) + (ctx.isEmpty() ? "" : "&context_value=" + ctx);
                java.util.Optional<JsonNode> res;
                try {
                    res = client.get(scope, q);
                } catch (IllegalStateException e) { // id refusé dans ce contexte : on passe
                    log.debug("JUDILIBRE : taxonomie {} : {}", q, e.getMessage());
                    continue;
                }
                if (res.isEmpty()) {
                    continue;
                }
                JsonNode result = res.get().path("result");
                if (result.isObject()) {
                    for (var e : result.properties()) {
                        JsonNode v = e.getValue();
                        taxa.add(new JudilibreStore.Taxon(id, ctx, e.getKey(),
                                v.isValueNode() ? v.asString("") : v.toString()));
                    }
                } else if (result.isArray()) {
                    for (JsonNode e : result) {
                        String key = e.isValueNode() ? e.asString("") : e.path("key").asString("");
                        String value = e.isValueNode() ? key : e.path("value").asString(key);
                        if (!key.isEmpty()) {
                            taxa.add(new JudilibreStore.Taxon(id, ctx, key, value));
                        }
                    }
                }
            }
        }
        if (!taxa.isEmpty()) {
            store.replaceTaxonomy(taxa);
        }
        log.info("JUDILIBRE : taxonomie, {} entrées", taxa.size());
    }

    // ------------------------------------------------------------------ rejeu, rétention, purge

    /**
     * Rejeu : reconstruit alex_mcp_judilibre.decision depuis les archives (dernier import complet puis passages suivants),
     * avec les mêmes règles d'écriture, puis applique les pierres tombales (purge.txt seulement si elles ont été
     * perdues). Aucun appel à l'API.
     */
    public Outcome replay() throws IOException {
        Run full = store.lastDone("FULL").orElseThrow(
                () -> new IllegalStateException("aucun import complet terminé : rien à rejouer"));
        long runId = store.createRun("REPLAY");
        int lots = 0;
        for (NdjsonArchive.Lot lot : archive.replayPlan(full.id())) {
            List<JsonNode> nodes = new ArrayList<>();
            archive.read(lot, nodes::add);
            int written = store.applyBatch(rows(nodes), lot.fetchedAt(), null, null, null, null);
            store.addRunCounts(runId, written, 0, 0);
            lots++;
        }
        int removed = store.applyTombstones();
        // purge.txt : secours seulement si les pierres tombales ont été perdues (schéma recréé) ; sinon une
        // décision supprimée puis republiée serait supprimée à tort
        java.nio.file.Path purge = archive.root().resolve(NdjsonArchive.PURGE);
        if (store.tombstones() == 0 && java.nio.file.Files.exists(purge)) {
            Instant now = clock.instant();
            for (String id : java.nio.file.Files.readAllLines(purge, StandardCharsets.UTF_8)) {
                if (!id.isBlank()) {
                    removed += store.delete(id.strip(), now) ? 1 : 0;
                }
            }
        }
        store.addRunCounts(runId, 0, 0, removed);
        store.setRunStatus(runId, "DONE", null);
        log.info("JUDILIBRE : rejeu de {} lot(s), {} décision(s) supprimée(s) ensuite, {} au total", lots, removed,
                store.decisions());
        return Outcome.DONE;
    }

    private void retain(long fullRunId) {
        try {
            int n = archive.retain(fullRunId, clock.instant().minus(ARCHIVE_DELTA_RETENTION));
            if (n > 0) {
                log.info("JUDILIBRE : {} répertoire(s) d'archives anciennes supprimé(s)", n);
            }
        } catch (IOException e) {
            log.warn("JUDILIBRE : rétention des archives impossible : {}", e.toString());
        }
    }

    private void purge() {
        try {
            int n = archive.purge();
            if (n > 0) {
                log.info("JUDILIBRE : purge des archives, {} ligne(s) de décisions supprimées retirée(s)", n);
            }
        } catch (IOException e) {
            log.warn("JUDILIBRE : purge des archives impossible : {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ pauses

    /** Vrai si la commande est en pause (elle sort alors sans appeler l'API) ; une pause échue est effacée. */
    boolean paused(Scope scope) {
        JudilibreStore.SyncState s = store.state();
        Instant until = s.pausedUntil(scope);
        if (until == null) {
            return false;
        }
        if (clock.instant().isBefore(until)) {
            log.warn("JUDILIBRE {} en pause quota jusqu'à {} ({}) : rien à faire avant", scope.db(), until,
                    s.pausedReason(scope));
            return true;
        }
        store.clearPause(scope);
        return false;
    }

    private Outcome paused(QuotaPauseException e, long runId) {
        store.pause(e.scope(), e.until(), e.reason());
        if (e.shared()) {
            store.pause(e.scope() == Scope.FULL ? Scope.DELTA : Scope.FULL, e.until(), e.reason());
        }
        if (runId > 0) {
            store.setRunStatus(runId, "PAUSED", e.getMessage());
        }
        log.warn("{} ; reprise après cette heure", e.getMessage());
        return Outcome.PAUSED;
    }

    private static String enc(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }
}
