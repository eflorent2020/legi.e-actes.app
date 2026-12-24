-- JUDILIBRE : copie locale exhaustive (docs/JUDILIBRE-importer.md §5).
-- Toutes les tables dans le schéma « judilibre » : le code existant (LEGI, CASS, CAPP) garde ses noms non
-- qualifiés et lit « public » (search_path inchangé) ; le nouveau code qualifie toujours ses tables.
-- Seul partage avec « public » : search_outbox (kind 'judilibre'). import_run n'est pas modifié.

CREATE SCHEMA judilibre;

-- Un passage : import complet, delta, contrôle, rejeu.
CREATE TABLE judilibre.run (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    kind          text        NOT NULL CHECK (kind IN ('FULL', 'DELTA', 'CHECK', 'REPLAY')),
    status        text        NOT NULL CHECK (status IN ('RUNNING', 'PAUSED', 'DONE', 'FAILED')),
    started_at    timestamptz NOT NULL DEFAULT now(),
    finished_at   timestamptz,
    created       integer     NOT NULL DEFAULT 0,  -- décisions ajoutées / mises à jour / supprimées
    updated       integer     NOT NULL DEFAULT 0,
    deleted       integer     NOT NULL DEFAULT 0,
    calls         integer     NOT NULL DEFAULT 0,  -- appels PISTE et octets reçus pendant le passage
    bytes         bigint      NOT NULL DEFAULT 0,
    error         text
);

CREATE TABLE judilibre.decision (
    id                  text PRIMARY KEY,          -- id JUDILIBRE (ObjectId 24 hex)
    jurisdiction        text NOT NULL,             -- cc / ca / tj / tcom / cph
    location            text,
    chamber             text,
    formation           text,
    type                text,
    solution            text,
    solution_alt        text,
    publication         text[] NOT NULL DEFAULT '{}',
    themes              text[] NOT NULL DEFAULT '{}',
    number              text,
    numbers             text[] NOT NULL DEFAULT '{}',
    ecli                text,
    portalis            text,
    nac                 text,
    source              text,
    decision_date       date,                      -- dates aberrantes conservées telles quelles (illisible : null)
    update_date         date,
    update_datetime     timestamptz,               -- version de la décision : update_datetime, sinon update_date à 00:00 UTC
    particular_interest boolean NOT NULL DEFAULT false,
    partial             boolean NOT NULL DEFAULT false,
    to_be_deleted       boolean NOT NULL DEFAULT false,
    file_types          text[] NOT NULL DEFAULT '{}',
    summary             text,
    text                text COMPRESSION lz4,      -- texte intégral pseudonymisé
    doc                 jsonb COMPRESSION lz4 NOT NULL, -- la réponse complète sauf text
    fetched_at          timestamptz NOT NULL DEFAULT now(),
    seen_run_id         bigint REFERENCES judilibre.run(id)
);
CREATE INDEX decision_juri_date_idx ON judilibre.decision (jurisdiction, decision_date);
CREATE INDEX decision_update_idx    ON judilibre.decision (update_datetime);
CREATE INDEX decision_ecli_idx      ON judilibre.decision (ecli);
CREATE INDEX decision_numbers_idx   ON judilibre.decision USING gin (numbers);

-- Décisions supprimées par JUDILIBRE : garde-fou contre toute réapparition (import complet, rejeu).
CREATE TABLE judilibre.tombstone (
    id          text PRIMARY KEY,
    deleted_at  timestamptz NOT NULL
);

-- Instantané de /taxonomy, rafraîchi chaque semaine.
CREATE TABLE judilibre.taxonomy (
    id            text NOT NULL,
    context_value text NOT NULL DEFAULT '',
    key           text NOT NULL,
    value         text NOT NULL,
    PRIMARY KEY (id, context_value, key)
);

-- Tranches d'un passage par /scan (reprise + contrôle). mode : creation (decision_date), update
-- (update_date, repli du delta), nodate (scan sans filtre de date, date_start = 0001-01-01).
CREATE TABLE judilibre.slice (
    run_id        bigint NOT NULL REFERENCES judilibre.run(id),
    jurisdiction  text   NOT NULL,
    mode          text   NOT NULL CHECK (mode IN ('creation', 'update', 'nodate')),
    date_start    date   NOT NULL,
    date_end      date   NOT NULL,
    status        text   NOT NULL CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED')),
    next_batch    text,                            -- curseur de reprise (query string renvoyée par /scan)
    expected      integer,                         -- total annoncé par le premier lot
    received      integer NOT NULL DEFAULT 0,
    error         text,
    updated_at    timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (run_id, jurisdiction, mode, date_start)
);

-- Journal brut de /transactionalhistory (idempotent).
CREATE TABLE judilibre.history (
    id      text        NOT NULL,
    action  text        NOT NULL CHECK (action IN ('created', 'updated', 'deleted')),
    at      timestamptz NOT NULL,
    applied boolean     NOT NULL DEFAULT false,
    PRIMARY KEY (id, action, at)
);

CREATE TABLE judilibre.sync_state (
    singleton           boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    history_date        timestamptz,               -- dernière opération appliquée
    last_delta_ok_at    timestamptz,               -- fin du dernier delta réussi
    last_full_run_id    bigint,
    last_check_at       timestamptz,
    full_paused_until   timestamptz,
    full_paused_reason  text,
    delta_paused_until  timestamptz,
    delta_paused_reason text
);
INSERT INTO judilibre.sync_state DEFAULT VALUES;

-- Résultat de chaque contrôle /stats.
CREATE TABLE judilibre.stats_snapshot (
    checked_at    timestamptz NOT NULL,
    jurisdiction  text        NOT NULL,
    year          integer     NOT NULL,            -- 0 = date absente
    remote_count  integer     NOT NULL,
    local_count   integer     NOT NULL,
    tolerance     integer     NOT NULL DEFAULT 0,
    PRIMARY KEY (checked_at, jurisdiction, year)
);

-- Consommation par jour UTC et par commande (budgets propres, dernier x-rate-limit).
CREATE TABLE judilibre.quota_usage (
    day             date    NOT NULL,
    scope           text    NOT NULL CHECK (scope IN ('full', 'delta')),
    calls           integer NOT NULL DEFAULT 0,
    bytes           bigint  NOT NULL DEFAULT 0,
    last_rate_limit jsonb,
    PRIMARY KEY (day, scope)
);

ALTER TABLE search_outbox DROP CONSTRAINT search_outbox_kind_check;
ALTER TABLE search_outbox ADD CONSTRAINT search_outbox_kind_check
    CHECK (kind IN ('article', 'texte', 'decision', 'judilibre'));
