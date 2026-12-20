package app.eactes.legi.search;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import app.eactes.legi.importer.DilaArchive.Dataset;

import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 */
@Service
public class SearchIndexer {

    private static final Logger log = LoggerFactory.getLogger(SearchIndexer.class);
    private static final DateTimeFormatter SUFFIX = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);

    /**
     * An indexed collection: alias name, index definition, outbox kind, datasets, document key and
     * source view. The key is the ES _id and the outbox doc_id: plain ids for the LEGI documents,
     * fond:texte_dir:id for the decisions — DILA ships a few JURITEXT ids twice (the same decision
     * under cass/global and its chamber branch, as two different editions), and each copy is its own
     * document.
     */
    enum Kind {
        ARTICLE("articles", "elasticsearch/articles.json", "article", Set.of(Dataset.LEGI), "id", """
                SELECT id, fond, num, etat, type, date_debut, date_fin, texte_cid, contexte, bloc_textuel, nota
                FROM article_courant"""),
        TEXTE("textes", "elasticsearch/textes.json", "texte", Set.of(Dataset.LEGI), "id", """
                SELECT id, cid, fond, nature, num, nor, etat, date_publi, date_texte, date_debut, date_fin,
                       titre, titrefull, nota
                FROM texte_courant"""),
        DECISION("decisions", "elasticsearch/decisions.json", "decision", Set.of(Dataset.CAPP, Dataset.CASS),
                "fond || ':' || texte_dir || ':' || id", """
                SELECT id, fond, ancien_id, nature, titre, date_dec, juridiction, solution, numero,
                       numeros_affaires, formation, siege_appel, publi_bull, bloc_textuel, sommaire
                FROM decision""");

        final String name;
        final String definition;
        final String outboxKind;
        final Set<Dataset> datasets;
        final String keyExpr;
        final String select;

        Kind(String name, String definition, String outboxKind, Set<Dataset> datasets, String keyExpr,
                String select) {
            this.name = name;
            this.definition = definition;
            this.outboxKind = outboxKind;
            this.datasets = datasets;
            this.keyExpr = keyExpr;
            this.select = select;
        }

        /** The select with the document key as an extra es_key column. */
        String keyedSelect() {
            return select.replaceFirst("SELECT ", "SELECT " + keyExpr + " AS es_key, ");
        }
    }

    private final ElasticsearchClient es;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String prefix;

    /** prefix: index/alias names are prefix_articles, prefix_textes ("legi" in production). */
    public SearchIndexer(ElasticsearchClient es, JdbcTemplate jdbc, ObjectMapper json,
            @org.springframework.beans.factory.annotation.Value("${legi.search.prefix}") String prefix) {
        this.es = es;
        this.jdbc = jdbc;
        this.json = json;
        this.prefix = prefix;
    }

    private String alias(Kind kind) {
        return prefix + "_" + kind.name;
    }

    /** Rebuilds every index from scratch, then empties the outbox entries they already cover. */
    public void rebuild() throws IOException {
        for (Kind kind : Kind.values()) {
            rebuild(kind);
        }
    }

    /** Applies the queued changes; rebuilds an index whose alias does not exist yet. */
    public void sync() throws IOException {
        update(java.util.Set.of());
    }

    /** Rebuilds the indices of the given datasets, applies the queued changes to the others. */
    public void update(java.util.Set<Dataset> rebuildDatasets) throws IOException {
        for (Kind kind : Kind.values()) {
            if (!java.util.Collections.disjoint(rebuildDatasets, kind.datasets)
                    || !es.indices().existsAlias(a -> a.name(alias(kind))).value()) {
                rebuild(kind);
                continue;
            }
            drainOutbox(kind);
        }
    }

    private void rebuild(Kind kind) throws IOException {
        Instant started = Instant.now();
        String index = alias(kind) + "_" + SUFFIX.format(started);
        try (InputStream def = new ClassPathResource(kind.definition).getInputStream()) {
            es.indices().create(c -> c.index(index).withJson(def));
        }
        log.info("rebuilding {} into {}", alias(kind), index);
        AtomicLong count = new AtomicLong();
        java.util.concurrent.atomic.AtomicReference<String> failure = new java.util.concurrent.atomic.AtomicReference<>();
        try (BulkIngester<Void> ingester = ingester(failure)) {
            jdbc.query(con -> {
                con.setAutoCommit(false);   // a server-side cursor needs a transaction
                var ps = con.prepareStatement(kind.keyedSelect());
                ps.setFetchSize(2000);
                return ps;
            }, rs -> {
                Map<String, Object> doc = document(kind, rs);
                String key = (String) doc.remove("es_key");
                ingester.add(op -> op.index(i -> i.index(index).id(key).document(doc)));
                long n = count.incrementAndGet();
                if (n % 100_000 == 0) {
                    log.info("{}: {} documents", index, n);
                }
            });
        }
        if (failure.get() != null) {
            es.indices().delete(d -> d.index(index));
            throw new IOException("rebuild of " + alias(kind) + " failed: " + failure.get());
        }
        es.indices().putSettings(s -> s.index(index).settings(x -> x.refreshInterval(t -> t.time("1s"))));
        es.indices().refresh(r -> r.index(index));
        Set<String> previous = es.indices().existsAlias(a -> a.name(alias(kind))).value()
                ? es.indices().getAlias(a -> a.name(alias(kind))).aliases().keySet()
                : Set.of();
        es.indices().updateAliases(u -> {
            for (String old : previous) {
                u.actions(a -> a.remove(r -> r.index(old).alias(alias(kind))));
            }
            return u.actions(a -> a.add(ad -> ad.index(index).alias(alias(kind))));
        });
        for (String old : previous) {
            es.indices().delete(d -> d.index(old));
        }
        // Changes queued before the rebuild started are in the new index.
        jdbc.update("DELETE FROM search_outbox WHERE kind = ? AND enqueued_at < ?",
                kind.outboxKind, java.sql.Timestamp.from(started));
        log.info("{} -> {}: {} documents in {} s", alias(kind), index, count.get(),
                java.time.Duration.between(started, Instant.now()).toSeconds());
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
    private BulkIngester<Void> ingester(java.util.concurrent.atomic.AtomicReference<String> failure) {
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
                                    failure.compareAndSet(null, i.id() + ": " + i.error().reason()));
                        }
                    }

                    @Override
                    public void afterBulk(long id, BulkRequest req, List<Void> ctx, Throwable error) {
                        failure.compareAndSet(null, String.valueOf(error));
                    }
                }));
    }
}
