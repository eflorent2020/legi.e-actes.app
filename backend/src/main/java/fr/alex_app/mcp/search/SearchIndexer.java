package fr.alex_app.mcp.search;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongConsumer;

import fr.alex_app.mcp.importer.DilaArchive.Dataset;

import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._helpers.bulk.BulkIngester;
import co.elastic.clients.elasticsearch._helpers.bulk.BulkListener;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Feeds Elasticsearch from Postgres (never from the XML): a full rebuild into a fresh index swapped in behind
 * an alias, or an incremental sync of the documents queued in search_outbox by the delta imports.
 * Postgres views article_courant / texte_courant give the one copy of each document to index.
 *
 * <p>A rebuild reads Postgres in keyset chunks and records in search_rebuild the key of the last chunk
 * Elasticsearch acknowledged. Stopped half-way, it carries on in the same index at the next reindex, sync or
 * search-sync, which resume it before draining the outbox (docs/JUDILIBRE-importer.md §10). Indices left
 * behind by a crash (neither behind the alias nor the running rebuild) are deleted at the start of each run.
 * Callers hold the importer lock: no import transaction commits while a rebuild runs, so purging the outbox
 * lines enqueued before the rebuild started loses nothing.
 */
@Service
public class SearchIndexer {

    private static final Logger log = LoggerFactory.getLogger(SearchIndexer.class);
    private static final DateTimeFormatter SUFFIX = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").withZone(ZoneOffset.UTC);

    /** Prefix of the keyset columns added to a rebuild chunk (removed from the indexed document). */
    static final String KEY_COLUMN = "rk_";
    /** Documents read from Postgres, sent and acknowledged before the rebuild's progress is recorded. */
    static final int CHUNK = 5000;
    /** JUDILIBRE decisions are ~16 KB each (full text): smaller chunks keep the importer's heap low. */
    static final int JUDILIBRE_CHUNK = 1000;

    /**
     * An indexed collection: alias name, index definition, outbox kind, datasets, document key, keyset and
     * source view. The key is the ES _id and the outbox doc_id: plain ids for the LEGI documents,
     * fond:texte_dir:id for the decisions — DILA ships a few JURITEXT ids twice (the same decision
     * under cass/global and its chamber branch, as two different editions), and each copy is its own
     * document. The keyset is a unique column list served by an index (article_courant_id_idx,
     * texte_version_courant_id_idx, the decision primary key).
     */
    enum Kind {
        ARTICLE("articles", "elasticsearch/articles.json", "article", Set.of(Dataset.LEGI), "id", List.of("id"), """
                SELECT id, fond, num, etat, type, date_debut, date_fin, texte_cid, contexte, bloc_textuel, nota
                FROM article_courant"""),
        TEXTE("textes", "elasticsearch/textes.json", "texte", Set.of(Dataset.LEGI), "id", List.of("id"), """
                SELECT id, cid, fond, nature, num, nor, etat, date_publi, date_texte, date_debut, date_fin,
                       titre, titrefull, nota
                FROM texte_courant"""),
        DECISION("decisions", "elasticsearch/decisions.json", "decision", Set.of(Dataset.CAPP, Dataset.CASS),
                "fond || ':' || texte_dir || ':' || id", List.of("id", "fond", "texte_dir"), """
                SELECT id, fond, ancien_id, nature, titre, date_dec, juridiction, solution, numero,
                       numeros_affaires, formation, siege_appel, publi_bull, bloc_textuel, sommaire
                FROM decision"""),
        /** JUDILIBRE decisions (docs/JUDILIBRE-importer.md §6), only with ALEX_MCP_JUDILIBRE_INDEX=true. */
        JUDILIBRE("judilibre", "elasticsearch/judilibre.json", "judilibre", Set.of(), "id", List.of("id"), """
                SELECT id, jurisdiction, location, chamber, formation, type, solution, solution_alt, publication,
                       themes, number, numbers, ecli, portalis, nac, source, decision_date, update_date,
                       particular_interest, partial, to_be_deleted, file_types, summary, text, doc
                FROM alex_mcp_judilibre.decision""");

        final String name;
        final String definition;
        final String outboxKind;
        final Set<Dataset> datasets;
        final String keyExpr;
        final List<String> keyCols;
        final String select;

        Kind(String name, String definition, String outboxKind, Set<Dataset> datasets, String keyExpr,
                List<String> keyCols, String select) {
            this.name = name;
            this.definition = definition;
            this.outboxKind = outboxKind;
            this.datasets = datasets;
            this.keyExpr = keyExpr;
            this.keyCols = keyCols;
            this.select = select;
        }

        /** The select with the document key as an extra es_key column. */
        String keyedSelect() {
            return select.replaceFirst("SELECT ", "SELECT " + keyExpr + " AS es_key, ");
        }

        /**
         * One chunk of a rebuild: the keyed select plus the keyset columns (rk_0…), after a given key when
         * {@code after}, in key order, LIMIT ?.
         */
        String chunkSelect(boolean after) {
            StringBuilder extra = new StringBuilder();
            for (int i = 0; i < keyCols.size(); i++) {
                extra.append(keyCols.get(i)).append(" AS ").append(KEY_COLUMN).append(i).append(", ");
            }
            String cols = String.join(", ", keyCols);
            String sql = keyedSelect().replaceFirst("SELECT ", "SELECT " + extra);
            if (after) {
                sql += " WHERE (" + cols + ") > (" + String.join(", ", Collections.nCopies(keyCols.size(), "?")) + ")";
            }
            return sql + " ORDER BY " + cols + " LIMIT ?";
        }
    }

    /** Where a rebuild stands: its index, start (database time), last acknowledged key (JSON) and count. */
    record Progress(String index, Timestamp started, String lastKey, long docs) {
    }

    /** A chunk sent to Elasticsearch and acknowledged: its size and the key of its last document (JSON). */
    record Chunk(int size, String lastKey) {
    }

    /** The first bulk error: a document Elasticsearch rejected, or a transport failure. */
    record Failure(String message, boolean rejected) {
    }

    private final ElasticsearchClient es;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String prefix;
    private final boolean judilibre;
    int chunk = CHUNK;
    /** Called with the running count after each chunk is recorded (tests stop a rebuild there). */
    LongConsumer afterChunk = n -> {
    };

    /**
     * prefix: index/alias names are prefix_articles, prefix_textes ("legi" in production); judilibre: build and
     * maintain prefix_judilibre (ALEX_MCP_JUDILIBRE_INDEX), otherwise that kind is ignored.
     */
    public SearchIndexer(ElasticsearchClient es, JdbcTemplate jdbc, ObjectMapper json,
            @Value("${alex.alex_mcp.search.prefix}") String prefix, @Value("${alex.alex_mcp.judilibre.index:false}") boolean judilibre) {
        this.es = es;
        this.jdbc = jdbc;
        this.json = json;
        this.prefix = prefix;
        this.judilibre = judilibre;
    }

    private int chunkSize(Kind kind) {
        return kind == Kind.JUDILIBRE ? Math.min(chunk, JUDILIBRE_CHUNK) : chunk;
    }

    /** The kinds this indexer maintains. */
    List<Kind> kinds() {
        return java.util.Arrays.stream(Kind.values()).filter(k -> k != Kind.JUDILIBRE || judilibre).toList();
    }

    String alias(Kind kind) {
        return prefix + "_" + kind.name;
    }

    /** Rebuilds every index (an interrupted rebuild carries on), then empties the outbox entries they cover. */
    public void rebuild() throws IOException {
        for (Kind kind : kinds()) {
            rebuild(kind);
        }
    }

    /** Resumes an interrupted rebuild, applies the queued changes; builds an index whose alias does not exist yet. */
    public void sync() throws IOException {
        update(Set.of());
    }

    /** Rebuilds the indices of the given datasets (and the interrupted ones), applies the queued changes to the others. */
    public void update(Set<Dataset> rebuildDatasets) throws IOException {
        update(rebuildDatasets, false);
    }

    /** {@link #update(Set)}, also rebuilding the JUDILIBRE index when {@code rebuildJudilibre} (after a replay). */
    public void update(Set<Dataset> rebuildDatasets, boolean rebuildJudilibre) throws IOException {
        for (Kind kind : kinds()) {
            // an interrupted rebuild comes first: draining into the old index would lose the changes to the
            // documents the rebuild has already passed
            if (running(kind) != null || !Collections.disjoint(rebuildDatasets, kind.datasets)
                    || (rebuildJudilibre && kind == Kind.JUDILIBRE)
                    || !es.indices().existsAlias(a -> a.name(alias(kind))).value()
                    || mappingOutdated(kind)) {
                rebuild(kind);
                continue;
            }
            dropOrphans(kind, null);
            drainOutbox(kind);
        }
    }

    /**
     * True when the index behind the alias does not have exactly the fields of the definition (a field added
     * or removed by a new version): with dynamic: strict, draining new documents into it would fail, so it is
     * rebuilt instead.
     */
    boolean mappingOutdated(Kind kind) throws IOException {
        Set<String> wanted;
        String wantedVersion;
        try (InputStream def = new ClassPathResource(kind.definition).getInputStream()) {
            JsonNode d = json.readTree(def).path("mappings");
            wanted = new java.util.TreeSet<>();
            d.path("properties").propertyNames().forEach(wanted::add);
            wantedVersion = d.path("_meta").path("document_version").asString("");
        }
        var mappings = es.indices().getMapping(g -> g.index(alias(kind))).mappings();
        for (var m : mappings.values()) {
            Set<String> live = new java.util.TreeSet<>(m.mappings().properties().keySet());
            var meta = m.mappings().meta();
            String liveVersion = meta == null || !meta.containsKey("document_version") ? ""
                    : meta.get("document_version").toJson().toString();
            if (!live.equals(wanted)) {
                log.info("{}: mapping changed ({} -> {}): rebuilding", alias(kind), live, wanted);
                return true;
            }
            if (!liveVersion.equals(wantedVersion)) {
                // same fields, documents built differently (mappings._meta.document_version)
                log.info("{}: document version {} -> {}: rebuilding", alias(kind), liveVersion, wantedVersion);
                return true;
            }
        }
        return false;
    }

    /** The RUNNING rebuild of this kind, or null. */
    Progress running(Kind kind) {
        List<Progress> p = jdbc.query(
                "SELECT index_name, started_at, last_key, docs FROM search_rebuild WHERE kind = ? AND status = 'RUNNING'",
                (rs, i) -> new Progress(rs.getString(1), rs.getTimestamp(2), rs.getString(3), rs.getLong(4)),
                kind.outboxKind);
        return p.isEmpty() ? null : p.get(0);
    }

    /** Deletes this kind's indices that are neither behind its alias nor {@code keep} (the running rebuild). */
    private void dropOrphans(Kind kind, String keep) throws IOException {
        var indices = es.indices().get(g -> g.index(alias(kind) + "_*").allowNoIndices(true)).indices();
        for (var e : indices.entrySet()) {
            boolean live = e.getValue().aliases() != null && e.getValue().aliases().containsKey(alias(kind));
            if (!live && !e.getKey().equals(keep)) {
                log.warn("{}: deleting orphan index {} (left by an interrupted rebuild)", alias(kind), e.getKey());
                es.indices().delete(d -> d.index(e.getKey()));
            }
        }
    }

    /** The interrupted rebuild if its index still exists, else a new one (index created, progress recorded). */
    private Progress start(Kind kind) throws IOException {
        Progress p = running(kind);
        if (p != null && es.indices().exists(e -> e.index(p.index())).value()) {
            log.info("resuming the rebuild of {} into {} after {} documents", alias(kind), p.index(), p.docs());
            return p;
        }
        Timestamp started = jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class);
        String index = alias(kind) + "_" + SUFFIX.format(started.toInstant());
        try (InputStream def = new ClassPathResource(kind.definition).getInputStream()) {
            es.indices().create(c -> c.index(index).withJson(def));
        }
        jdbc.update("""
                INSERT INTO search_rebuild (kind, index_name, started_at, last_key, docs, status, error, updated_at)
                VALUES (?, ?, ?, NULL, 0, 'RUNNING', NULL, clock_timestamp())
                ON CONFLICT (kind) DO UPDATE SET index_name = EXCLUDED.index_name, started_at = EXCLUDED.started_at,
                    last_key = NULL, docs = 0, status = 'RUNNING', error = NULL, updated_at = clock_timestamp()""",
                kind.outboxKind, index, started);
        log.info("rebuilding {} into {}", alias(kind), index);
        return new Progress(index, started, null, 0);
    }

    private void rebuild(Kind kind) throws IOException {
        Progress p = start(kind);
        dropOrphans(kind, p.index());
        String index = p.index();
        String lastKey = p.lastKey();
        long count = p.docs();
        while (true) {
            Chunk c = indexChunk(kind, index, lastKey);
            if (c.size() == 0) {
                break;
            }
            lastKey = c.lastKey();
            count += c.size();
            jdbc.update("UPDATE search_rebuild SET last_key = ?, docs = ?, updated_at = clock_timestamp() WHERE kind = ?",
                    lastKey, count, kind.outboxKind);
            if (count / 100_000 != (count - c.size()) / 100_000) {
                log.info("{}: {} documents", index, count);
            }
            afterChunk.accept(count);
            if (c.size() < chunkSize(kind)) {
                break;
            }
        }
        swap(kind, index);
        // Changes queued before the rebuild started are in the new index; later ones are drained next.
        jdbc.update("DELETE FROM search_outbox WHERE kind = ? AND enqueued_at < ?", kind.outboxKind, p.started());
        jdbc.update("UPDATE search_rebuild SET status = 'DONE', updated_at = clock_timestamp() WHERE kind = ?",
                kind.outboxKind);
        log.info("{} -> {}: {} documents, {} s since the rebuild started", alias(kind), index, count,
                Duration.between(p.started().toInstant(), Instant.now()).toSeconds());
        // what changed since it started (a resumed rebuild: the writes made between the crash and now)
        drainOutbox(kind);
    }

    /** Opens the new index to searches and moves the alias to it in one step; the previous index goes. */
    private void swap(Kind kind, String index) throws IOException {
        es.indices().putSettings(s -> s.index(index).settings(x -> x.refreshInterval(t -> t.time("1s"))));
        es.indices().refresh(r -> r.index(index));
        Set<String> previous = new java.util.HashSet<>(es.indices().existsAlias(a -> a.name(alias(kind))).value()
                ? es.indices().getAlias(a -> a.name(alias(kind))).aliases().keySet()
                : Set.of());
        previous.remove(index);
        es.indices().updateAliases(u -> {
            for (String old : previous) {
                u.actions(a -> a.remove(r -> r.index(old).alias(alias(kind))));
            }
            return u.actions(a -> a.add(ad -> ad.index(index).alias(alias(kind))));
        });
        for (String old : previous) {
            es.indices().delete(d -> d.index(old));
        }
    }

    /**
     * Reads the chunk after {@code lastKey}, indexes it and waits until Elasticsearch has acknowledged it. A
     * rejected document fails the rebuild (FAILED, index deleted: resuming would fail again); a transport
     * error leaves it RUNNING, resumed from the last recorded chunk.
     */
    private Chunk indexChunk(Kind kind, String index, String lastKey) throws IOException {
        List<String> after = lastKey == null ? List.of() : List.of(json.readValue(lastKey, String[].class));
        List<String> last = new ArrayList<>();
        AtomicLong n = new AtomicLong();
        AtomicReference<Failure> failure = new AtomicReference<>();
        try (BulkIngester<Void> ingester = ingester(failure)) {   // close() waits for every bulk response
            jdbc.query(kind.chunkSelect(!after.isEmpty()), ps -> {
                int i = 1;
                for (String v : after) {
                    ps.setString(i++, v);
                }
                ps.setInt(i, chunkSize(kind));
            }, rs -> {
                Map<String, Object> doc = document(kind, rs);
                String key = (String) doc.remove("es_key");
                last.clear();
                for (int i = 0; i < kind.keyCols.size(); i++) {
                    last.add(rs.getString(KEY_COLUMN + i));
                    doc.remove(KEY_COLUMN + i);
                }
                ingester.add(op -> op.index(x -> x.index(index).id(key).document(doc)));
                n.incrementAndGet();
            });
        }
        Failure f = failure.get();
        if (f != null && f.rejected()) {
            es.indices().delete(d -> d.index(index));
            jdbc.update("UPDATE search_rebuild SET status = 'FAILED', error = ?, updated_at = clock_timestamp() WHERE kind = ?",
                    f.message(), kind.outboxKind);
            throw new IOException("rebuild of " + alias(kind) + " failed: " + f.message());
        }
        if (f != null) {
            throw new IOException("rebuild of " + alias(kind) + " interrupted (the next run resumes it): " + f.message());
        }
        return new Chunk(n.intValue(), n.get() == 0 ? lastKey : json.writeValueAsString(last));
    }

    private void drainOutbox(Kind kind) throws IOException {
        long total = 0;
        while (true) {
            List<Map<String, Object>> batch = jdbc.queryForList(
                    "SELECT doc_id, enqueued_at FROM search_outbox WHERE kind = ? ORDER BY enqueued_at LIMIT 1000",
                    kind.outboxKind);
            if (batch.isEmpty()) {
                break;
            }
            List<String> ids = batch.stream().map(r -> (String) r.get("doc_id")).toList();
            Map<String, Map<String, Object>> docs = new HashMap<>();
            jdbc.query(kind.keyedSelect() + " WHERE " + kind.keyExpr + " = ANY (?)",
                    ps -> ps.setArray(1, ps.getConnection().createArrayOf("text", ids.toArray())),
                    rs -> {
                        Map<String, Object> doc = document(kind, rs);
                        docs.put((String) doc.remove("es_key"), doc);
                    });
            List<BulkOperation> ops = new ArrayList<>();
            for (String id : ids) {
                Map<String, Object> doc = docs.get(id);
                ops.add(doc == null
                        ? BulkOperation.of(o -> o.delete(d -> d.index(alias(kind)).id(id)))
                        : BulkOperation.of(o -> o.index(i -> i.index(alias(kind)).id(id).document(doc))));
            }
            BulkResponse res = es.bulk(BulkRequest.of(b -> b.operations(ops)));
            for (BulkResponseItem item : res.items()) {
                // a delete of a document that was never indexed is fine
                if (item.error() != null && item.status() != 404) {
                    throw new IOException("indexing " + item.id() + ": " + item.error().reason());
                }
            }
            for (Map<String, Object> r : batch) {
                jdbc.update("DELETE FROM search_outbox WHERE doc_id = ? AND enqueued_at = ?",
                        r.get("doc_id"), r.get("enqueued_at"));
            }
            total += ids.size();
        }
        if (total > 0) {
            log.info("{}: {} documents synced", alias(kind), total);
        }
    }

    private Map<String, Object> document(Kind kind, java.sql.ResultSet rs) throws java.sql.SQLException {
        if (kind == Kind.JUDILIBRE) {
            return judilibreDocument(rs);
        }
        Map<String, Object> doc = new HashMap<>();
        var md = rs.getMetaData();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            String col = md.getColumnLabel(i);
            Object v = rs.getObject(i);
            if (v == null) {
                continue;
            }
            switch (col) {
                case "contexte" -> context(doc, json.readTree(v.toString()));
                case "bloc_textuel" -> doc.put("contenu", Jsoup.parse(v.toString()).text());
                case "nota" -> doc.put("nota", Jsoup.parse(v.toString()).text());
                case "sommaire" -> doc.put("sommaire", sommaire(json.readTree(v.toString())));
                case "numeros_affaires" -> doc.put(col, List.of((String[]) ((java.sql.Array) v).getArray()));
                default -> doc.put(col, v instanceof java.sql.Date d ? d.toLocalDate().toString() : v.toString());
            }
        }
        return doc;
    }

    /** A alex_mcp_judilibre.decision row as its ES document; es_key and the keyset columns are kept for the caller. */
    private Map<String, Object> judilibreDocument(java.sql.ResultSet rs) throws java.sql.SQLException {
        Map<String, Object> columns = new HashMap<>();
        String text = null;
        JsonNode stored = null;
        var md = rs.getMetaData();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            String col = md.getColumnLabel(i);
            Object v = rs.getObject(i);
            switch (col) {
                case "text" -> text = (String) v;
                case "doc" -> stored = json.readTree(v.toString());
                default -> columns.put(col, column(v));
            }
        }
        return JudilibreDocument.of(columns, text, stored);
    }

    /** A JDBC value as an ES value: arrays as lists (empty: left out), dates as ISO strings, booleans as is. */
    private static Object column(Object v) throws java.sql.SQLException {
        if (v instanceof java.sql.Array a) {
            List<String> l = List.of((String[]) a.getArray());
            return l.isEmpty() ? null : l;
        }
        if (v instanceof java.sql.Date d) {
            return d.toLocalDate().toString();
        }
        return v instanceof Boolean ? v : v == null ? null : v.toString();
    }

    /** The headnotes of a decision (SCT + ANA entries) as one searchable text. */
    private static String sommaire(JsonNode sommaire) {
        List<String> out = new ArrayList<>();
        for (JsonNode s : sommaire) {
            String t = s.path("texte").asString(null);
            if (t != null) {
                out.add(t);
            }
        }
        return out.isEmpty() ? null : String.join(" — ", out);
    }

    /** Text title (the current one, else the latest) and section titles from an article's CONTEXTE. */
    private static void context(Map<String, Object> doc, JsonNode ctx) {
        if (ctx.hasNonNull("nature")) {
            doc.put("texte_nature", ctx.get("nature").asString());
        }
        String titre = null;
        String latest = "";
        for (JsonNode t : ctx.path("titres")) {
            String fin = t.path("fin").asString("");
            if (fin.compareTo(latest) >= 0) {
                latest = fin;
                titre = t.path("titre").asString(null);
            }
        }
        if (titre != null) {
            doc.put("texte_titre", titre);
        }
        List<String> sections = new ArrayList<>();
        for (JsonNode level : ctx.path("tm")) {
            for (JsonNode t : level) {
                sections.add(t.path("titre").asString(""));
            }
        }
        if (!sections.isEmpty()) {
            doc.put("sections", String.join(" / ", sections));
        }
    }

    /** Bulk loader; the first error (listeners run on the ingester's threads) is kept in failure. */
    private BulkIngester<Void> ingester(AtomicReference<Failure> failure) {
        return BulkIngester.of(b -> b.client(es)
                .maxOperations(2000)
                .maxSize(8 * 1024 * 1024)
                .maxConcurrentRequests(3)
                .flushInterval(5, TimeUnit.SECONDS)
                .listener(new BulkListener<Void>() {
                    @Override
                    public void beforeBulk(long id, BulkRequest req, List<Void> ctx) {
                    }

                    @Override
                    public void afterBulk(long id, BulkRequest req, List<Void> ctx, BulkResponse res) {
                        if (res.errors()) {
                            res.items().stream().filter(i -> i.error() != null).findFirst().ifPresent(i ->
                                    failure.compareAndSet(null, new Failure(i.id() + ": " + i.error().reason(), true)));
                        }
                    }

                    @Override
                    public void afterBulk(long id, BulkRequest req, List<Void> ctx, Throwable error) {
                        failure.compareAndSet(null, new Failure(String.valueOf(error), false));
                    }
                }));
    }
}
