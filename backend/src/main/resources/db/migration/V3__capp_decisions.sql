-- The jurisprudence datasets (CAPP: the court-of-appeal decisions; CASS: the Cour de cassation).
-- A decision is a
-- single-version document — no chronicle, no versions, no STRUCTURE — so the LEGI text/article
-- model does not fit and it gets its own tables. Its LIENS live in decision_lien so a FULL
-- re-import of one dataset (which truncates its tables) never touches the other's links.

-- Schémas (docs/DATAMODEL.md) : tables Légifrance dans alex_mcp_legi, tables techniques dans alex_mcp.
SET LOCAL search_path TO alex_mcp_legi, alex_mcp;

ALTER TABLE import_run ADD COLUMN dataset text NOT NULL DEFAULT 'LEGI' CHECK (dataset IN ('LEGI', 'CAPP', 'CASS'));

ALTER TABLE search_outbox DROP CONSTRAINT search_outbox_kind_check;
ALTER TABLE search_outbox ADD CONSTRAINT search_outbox_kind_check CHECK (kind IN ('article', 'texte', 'decision'));

CREATE TABLE decision (
    id               text     NOT NULL,              -- JURITEXT…
    fond             text     NOT NULL,              -- capp / cass
    texte_dir        text     NOT NULL,              -- 'global', or a Cour de cassation branch ('civile'…)
    ancien_id        text,
    origine          text,                           -- JURI
    url              text,
    nature           text,                           -- ARRET, DECISION…
    titre            text,
    date_dec         date,
    juridiction      text,
    numero           text,
    solution         text,
    numeros_affaires text[],
    publi_bull       boolean,                        -- PUBLI_BULL@publie
    formation        text,
    form_dec_att     text,                           -- the attacked decision (FORM_DEC_ATT)
    date_dec_att     date,
    siege_appel      text,
    juri_prem        text,
    lieu_prem        text,
    demandeur        text,
    defendeur        text,
    president        text,
    avocat_gl        text,
    avocats          text,
    rapporteur       text,
    bloc_textuel     text,
    sommaire         jsonb    NOT NULL DEFAULT '[]', -- SOMMAIRE: SCT {"kind","id","type","texte"} + ANA {"kind","id","texte"}
    citation_jp      text,
    import_run_id    bigint   NOT NULL REFERENCES import_run(id),
    PRIMARY KEY (id, fond, texte_dir)
);
CREATE INDEX decision_date_idx ON decision (date_dec);
CREATE INDEX decision_juridiction_idx ON decision (juridiction);

CREATE TABLE decision_lien (
    source_id      text     NOT NULL,                -- JURITEXT…
    source_fond    text     NOT NULL,
    source_dir     text     NOT NULL,
    position       integer  NOT NULL,
    typelien       text,                             -- CITATION, CITE…
    sens           text,                             -- source / cible
    id             text,                             -- target: LEGIARTI…, LEGITEXT…, JORFTEXT…
    cidtexte       text,
    naturetexte    text,
    numtexte       text,
    nortexte       text,
    datesignatexte date,
    num            text,
    libelle        text,
    PRIMARY KEY (source_id, source_fond, source_dir, position)
);
CREATE INDEX decision_lien_target_idx ON decision_lien (id);
