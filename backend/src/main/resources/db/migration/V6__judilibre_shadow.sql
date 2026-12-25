-- Mode shadow (docs/JUDILIBRE-importer.md §11) : la réponse live est servie, et sa comparaison légère (ids
-- seulement) avec la copie locale est agrégée ici par jour, version de la traduction /search et catégorie.
-- Seules les requêtes « compared » entrent dans les taux ; les autres issues sont comptées à part et ne
-- peuvent ni dégrader ni améliorer un critère.
-- Schémas (docs/DATAMODEL.md) : tables Légifrance dans alex_mcp_legi, tables techniques dans alex_mcp.
SET LOCAL search_path TO alex_mcp_legi, alex_mcp;

CREATE TABLE alex_mcp_judilibre.shadow_daily (
    day                  date    NOT NULL,
    translation_version  integer NOT NULL,          -- SearchTranslation.VERSION : +1 à chaque correction
    category             text    NOT NULL,          -- numero / visa / filtres / texte / decision
    requests             integer NOT NULL DEFAULT 0, -- requêtes live vues
    compared             integer NOT NULL DEFAULT 0, -- seule base des taux ci-dessous
    dropped              integer NOT NULL DEFAULT 0, -- abandonnées (file pleine)
    live_errors          integer NOT NULL DEFAULT 0, -- exclues : live en erreur
    live_errors_local_ok integer NOT NULL DEFAULT 0, --   … dont le local a répondu (disponibilité, informatif)
    live_rejected        integer NOT NULL DEFAULT 0, -- exclues : requête refusée par le live (4xx)
    local_stale          integer NOT NULL DEFAULT 0, -- exclues : copie locale en retard
    pending_sync         integer NOT NULL DEFAULT 0, -- exclues : décision publiée depuis la dernière synchro
    live_ids             integer NOT NULL DEFAULT 0, -- /search : ids live vus (requêtes compared)
    not_synced           integer NOT NULL DEFAULT 0, -- /search : ids live absents de la base locale
    local_errors         integer NOT NULL DEFAULT 0, -- compte contre le local
    overlap_sum          double precision NOT NULL DEFAULT 0, -- moyenne du recouvrement = overlap_sum / compared
    first_equal          integer NOT NULL DEFAULT 0, -- même premier id
    total_equal          integer NOT NULL DEFAULT 0, -- même total (à 0,1 % près)
    found                integer NOT NULL DEFAULT 0, -- decision : présente localement
    PRIMARY KEY (day, translation_version, category)
);

-- Les pires écarts, pour corriger la traduction /search : au plus 1000 lignes, 30 jours.
CREATE TABLE alex_mcp_judilibre.shadow_miss (
    at                   timestamptz NOT NULL,
    translation_version  integer     NOT NULL,
    category             text        NOT NULL,
    params               jsonb       NOT NULL,      -- paramètres de la requête (ni réponse, ni texte)
    live_ids             text[]      NOT NULL,
    local_ids            text[]      NOT NULL,
    overlap              double precision NOT NULL
);
CREATE INDEX shadow_miss_at_idx ON alex_mcp_judilibre.shadow_miss (at);
