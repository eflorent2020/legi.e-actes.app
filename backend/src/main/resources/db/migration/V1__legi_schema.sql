-- LEGI data model: a mirror of the DILA archive. One table per document type, one row per XML file, keyed
-- like the file's path in the archive: (id, fond, texte_dir). The importer replaces a document as a whole
-- (deltas carry whole documents) and liste_suppression_legi.dat deletes exactly the files it lists.
-- DTD: DTD_LEGIFRANCE_20181017 (legi/*.dtd). See docs/DATAMODEL.md.
--
-- Conventions
--   * ids are the DILA ids (LEGIARTI…, LEGISCTA…, LEGITEXT…, JORFTEXT…).
--   * fond: archive branch, one of code_en_vigueur, code_non_vigueur, TNC_en_vigueur, TNC_non_vigueur
--     (TNC = textes non codifiés). texte_dir: the TEXT folder the file is under (JORFTEXT… / LEGITEXT…).
--     DILA ships ~15k documents twice (mostly a stale TNC_en_vigueur copy next to the TNC_non_vigueur one):
--     every copy is kept; the *_courant views pick one per id.
--   * dates are DATE; DILA's "no end" sentinel 2999-01-01 is kept as is (the API returns it).
--   * empty XML elements/attributes are NULL.
--   * HTML content (CONTENU) is stored verbatim, lz4-compressed in TOAST.

-- ---------------------------------------------------------------------------------------------------
-- Imports: one row per archive applied (Freemium_legi_global_* = FULL, LEGI_* = DELTA).
-- Schémas (docs/DATAMODEL.md) : tables Légifrance dans alex_mcp_legi, tables techniques dans alex_mcp.
SET LOCAL search_path TO alex_mcp_legi, alex_mcp;

CREATE TABLE alex_mcp.import_run (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    archive       text        NOT NULL UNIQUE,         -- file name, e.g. LEGI_20261108-210452.tar.gz
    kind          text        NOT NULL CHECK (kind IN ('FULL', 'DELTA')),
    archive_ts    timestamp   NOT NULL,                -- from the file name (DILA publication time)
    status        text        NOT NULL CHECK (status IN ('RUNNING', 'DONE', 'FAILED')),
    started_at    timestamptz NOT NULL DEFAULT now(),
    finished_at   timestamptz,
    files         integer,                             -- XML documents read
    deleted       integer,                             -- documents removed by liste_suppression_legi.dat
    failed        integer,                             -- unparseable documents, skipped (see error)
    error         text                                 -- FAILED: the cause; DONE: the first skipped documents
);
COMMENT ON TABLE alex_mcp.import_run IS
    'Archives applied by the importer; sync applies the deltas newer than the last DONE archive_ts.';

-- ---------------------------------------------------------------------------------------------------
-- TEXTE_VERSION (texte/version/LEGITEXT….xml): metadata and front matter of a text.
CREATE TABLE texte_version (
    id                    text NOT NULL,               -- LEGITEXT…
    fond                  text NOT NULL,
    texte_dir             text NOT NULL,
    cid                   text NOT NULL,               -- chronical id: JORFTEXT… (LODA) or LEGITEXT… (codes)
    nature                text,                        -- META_COMMUN/NATURE: CODE, LOI, DECRET, ARRETE, …
    ancien_id             text,
    origine               text,                        -- LEGI
    url                   text,                        -- META_COMMUN/URL (relative path in the archive)
    num                   text,
    num_parution          text,
    num_sequence          integer,
    nor                   text,
    date_publi            date,
    date_texte            date,
    derniere_modification date,
    versions_a_venir      date[],
    origine_publi         text,
    page_deb_publi        text,
    page_fin_publi        text,
    titre                 text,
    titrefull             text,
    etat                  text,                        -- VIGUEUR, ABROGE, ABROGE_DIFF, MODIFIE, …
    date_debut            date,
    date_fin              date,
    autorite              text,
    ministere             text,
    visas                 text COMPRESSION lz4,        -- HTML
    signataires           text COMPRESSION lz4,        -- HTML
    tp                    text COMPRESSION lz4,        -- HTML: travaux préparatoires
    nota                  text COMPRESSION lz4,        -- HTML
    abro                  text COMPRESSION lz4,        -- HTML: abrogations
    rect                  text COMPRESSION lz4,        -- HTML: rectifications
    import_run_id         bigint NOT NULL REFERENCES import_run (id),
    PRIMARY KEY (id, fond, texte_dir)
);
CREATE INDEX texte_version_cid_idx ON texte_version (cid);
CREATE INDEX texte_version_dir_idx ON texte_version (texte_dir, fond);
CREATE INDEX texte_version_nature_idx ON texte_version (nature, etat);
CREATE INDEX texte_version_nor_idx ON texte_version (nor) WHERE nor IS NOT NULL;
CREATE INDEX texte_version_num_idx ON texte_version (num) WHERE num IS NOT NULL;

-- TEXTELR (texte/struct/LEGITEXT….xml): versions of a text and its top-level table of contents.
CREATE TABLE texte_struct (
    id             text NOT NULL,                      -- LEGITEXT… (same id as texte_version)
    fond           text NOT NULL,
    texte_dir      text NOT NULL,
    cid            text NOT NULL,
    nature         text,
    -- VERSIONS/VERSION: [{"etat", "id", "num", "debut", "fin"}] in document order
    versions       jsonb NOT NULL DEFAULT '[]',
    import_run_id  bigint NOT NULL REFERENCES import_run (id),
    PRIMARY KEY (id, fond, texte_dir)
);
CREATE INDEX texte_struct_cid_idx ON texte_struct (cid);

-- SECTION_TA (section_ta/LEGISCTA….xml): one section ("têtier") of a text.
CREATE TABLE section_ta (
    id             text NOT NULL,                      -- LEGISCTA…
    fond           text NOT NULL,
    texte_dir      text NOT NULL,
    titre_ta       text,
    commentaire    text,
    texte_cid      text,                               -- CONTEXTE/TEXTE/@cid
    -- CONTEXTE/TEXTE: {"cid", "nature", "num", "nor", "date_publi", "date_signature", "num_parution_jo",
    --   "autorite", "ministere", "titres": [{"id_txt", "c_titre_court", "debut", "fin", "titre"}],
    --   "tm": [[{"id", "debut", "fin", "titre"} of level 1…], [level 2…], …]}
    contexte       jsonb NOT NULL DEFAULT '{}',
    import_run_id  bigint NOT NULL REFERENCES import_run (id),
    PRIMARY KEY (id, fond, texte_dir)
);
CREATE INDEX section_ta_texte_cid_idx ON section_ta (texte_cid);

-- ARTICLE (article/LEGIARTI….xml): one version of an article.
CREATE TABLE article (
    id             text NOT NULL,                      -- LEGIARTI…
    fond           text NOT NULL,
    texte_dir      text NOT NULL,
    nature         text,                               -- META_COMMUN/NATURE (Article)
    ancien_id      text,
    origine        text,
    url            text,
    num            text,
    etat           text,
    date_debut     date,
    date_fin       date,
    type           text,                               -- AUTONOME, ENTIEREMENT_MODIF, PARTIELLEMENT_MODIF, …
    texte_cid      text,                               -- CONTEXTE/TEXTE/@cid
    contexte       jsonb NOT NULL DEFAULT '{}',        -- same shape as section_ta.contexte
    -- VERSIONS/VERSION: [{"etat", "id", "num", "debut", "fin", "origine"}]: every version of this article
    versions       jsonb NOT NULL DEFAULT '[]',
    bloc_textuel   text COMPRESSION lz4,               -- HTML
    nota           text COMPRESSION lz4,               -- HTML
    import_run_id  bigint NOT NULL REFERENCES import_run (id),
    PRIMARY KEY (id, fond, texte_dir)
);
CREATE INDEX article_texte_cid_idx ON article (texte_cid, num);
CREATE INDEX article_num_idx ON article (num);

-- Children of a TEXTELR/STRUCT or a SECTION_TA/STRUCTURE_TA, in document order: links to sections
-- (LIEN_SECTION_TA, kind S) and to articles (LIEN_ART, kind A), each with its validity period.
CREATE TABLE structure_item (
    parent_id    text     NOT NULL,                    -- LEGITEXT… (texte_struct) or LEGISCTA… (section_ta)
    parent_fond  text     NOT NULL,
    parent_dir   text     NOT NULL,
    position     integer  NOT NULL,
    kind         char(1)  NOT NULL CHECK (kind IN ('S', 'A')),
    id           text     NOT NULL,                    -- LEGISCTA… / LEGIARTI…
    cid          text,                                 -- sections only
    num          text,                                 -- articles only
    niv          smallint,                             -- sections only: depth
    etat         text,
    debut        date,
    fin          date,
    origine      text,                                 -- articles only
    url          text,                                 -- sections only
    titre        text,                                 -- sections only: element text
    PRIMARY KEY (parent_id, parent_fond, parent_dir, position)
);
CREATE INDEX structure_item_id_idx ON structure_item (id);

-- LIENS/LIEN of an ARTICLE or a TEXTE_VERSION, in document order: citations, modifications,
-- codifications… The reverse lookup (who points to X) goes through lien_target_idx.
CREATE TABLE lien (
    source_id       text     NOT NULL,                 -- LEGIARTI… or LEGITEXT…
    source_fond     text     NOT NULL,
    source_dir      text     NOT NULL,
    position        integer  NOT NULL,
    typelien        text,                              -- CITATION, MODIFIE, ABROGE, CODIFICATION, …
    sens            text,                              -- source / cible
    id              text,                              -- target: LEGIARTI…, JORFTEXT…, …
    cidtexte        text,
    naturetexte     text,
    numtexte        text,
    nortexte        text,
    datesignatexte  date,
    num             text,                              -- article number of the target, if any
    libelle         text,                              -- element text
    PRIMARY KEY (source_id, source_fond, source_dir, position)
);
CREATE INDEX lien_target_idx ON lien (id);
CREATE INDEX lien_cidtexte_idx ON lien (cidtexte);

-- ELI (legi/global/eli/…): versions.xml of /eli/<nature>/<y>/<m>/<d>/<nor>/jo/<texte|article_N>, and the
-- symbolic links /eli/<nature>/<y>/<m>/<d>/<num> -> <nor> (aliases by text number).
CREATE TABLE eli_version (
    eli       text     NOT NULL,                       -- /eli/loi_organique/2004/2/27/DOMX0300085L/jo/article_198
    position  integer  NOT NULL,
    id        text     NOT NULL,                       -- JORFARTI…, LEGIARTI…, JORFTEXT…, LEGITEXT…
    debut     date,
    fin       date,
    etat      text,
    PRIMARY KEY (eli, position)
);
CREATE INDEX eli_version_id_idx ON eli_version (id);

CREATE TABLE eli_alias (
    alias   text PRIMARY KEY,                          -- /eli/loi_organique/2004/2/27/2004-192
    target  text NOT NULL                              -- link target, relative: DOMX0300085L
);

-- ---------------------------------------------------------------------------------------------------
-- Search index feed: documents changed by a delta, drained by the Elasticsearch sync (then deleted).
CREATE TABLE alex_mcp.search_outbox (
    doc_id       text PRIMARY KEY,                     -- LEGIARTI… / LEGITEXT…
    kind         text NOT NULL CHECK (kind IN ('article', 'texte')),
    enqueued_at  timestamptz NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------------------------------------
-- One copy per id. When DILA ships a document in several places, the current copy is the one whose text
-- (texte_version of the same fond and texte_dir) was modified last; on a tie the *_non_vigueur copy (the
-- *_en_vigueur one is a stale leftover, typically ABROGE_DIFF where the other says ABROGE); then texte_dir.
-- Measured on the full dump of 2026-11-08: 15,542 such documents, 99 % TNC_en_vigueur + TNC_non_vigueur.
CREATE VIEW texte_courant AS
SELECT DISTINCT ON (t.id) t.*
FROM texte_version t
ORDER BY t.id, t.derniere_modification DESC NULLS LAST, (t.fond LIKE '%non_vigueur') DESC, t.texte_dir DESC;

CREATE VIEW article_courant AS
SELECT DISTINCT ON (a.id) a.*
FROM article a
LEFT JOIN LATERAL (SELECT max(v.derniere_modification) AS modif FROM texte_version v
                   WHERE v.texte_dir = a.texte_dir AND v.fond = a.fond) m ON true
ORDER BY a.id, m.modif DESC NULLS LAST, (a.fond LIKE '%non_vigueur') DESC, a.texte_dir DESC;

CREATE VIEW section_courante AS
SELECT DISTINCT ON (s.id) s.*
FROM section_ta s
LEFT JOIN LATERAL (SELECT max(v.derniere_modification) AS modif FROM texte_version v
                   WHERE v.texte_dir = s.texte_dir AND v.fond = s.fond) m ON true
ORDER BY s.id, m.modif DESC NULLS LAST, (s.fond LIKE '%non_vigueur') DESC, s.texte_dir DESC;
