-- Resumable Elasticsearch rebuilds (docs/JUDILIBRE-importer.md §10).
--
-- One row per indexed collection (search_outbox kind): the index being built, when the rebuild started
-- (database time, compared with search_outbox.enqueued_at) and the key of the last document acknowledged by
-- Elasticsearch. A rebuild stopped half-way (crash, container stop, deploy) is RUNNING: the next reindex,
-- sync or search-sync carries on in the same index from last_key instead of starting over.
-- Schémas (docs/DATAMODEL.md) : tables Légifrance dans alex_mcp_legi, tables techniques dans alex_mcp.
SET LOCAL search_path TO alex_mcp_legi, alex_mcp;

CREATE TABLE alex_mcp.search_rebuild (
    kind        text        PRIMARY KEY,                        -- search_outbox kind: article, texte, decision…
    index_name  text        NOT NULL,                           -- e.g. legi_articles_20261224093000
    started_at  timestamptz NOT NULL,
    last_key    text,                                           -- JSON array of the keyset columns; NULL: nothing yet
    docs        bigint      NOT NULL DEFAULT 0,
    status      text        NOT NULL CHECK (status IN ('RUNNING', 'DONE', 'FAILED')),
    error       text,
    updated_at  timestamptz NOT NULL DEFAULT clock_timestamp()
);

-- The time of the write, not of the start of its transaction (now()): a rebuild purges the outbox lines
-- enqueued before it started, and a long transaction must not look older than it is.
ALTER TABLE search_outbox ALTER COLUMN enqueued_at SET DEFAULT clock_timestamp();
