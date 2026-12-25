-- One-shot (décembre 2026) : range les tables de l'ancien « public » et de « judilibre » dans les schémas
-- alex_mcp_legi, alex_mcp_judilibre et alex_mcp (docs/DATAMODEL.md). Pas une migration Flyway : à lancer une
-- seule fois, application arrêtée, AVANT de démarrer la version qui lit les nouveaux schémas (DEPLOY.md).
--
--   docker compose stop api && docker compose exec -T db psql -U legi -d legi -v ON_ERROR_STOP=1 \
--       < deploy/oneshot/2026-12-reorg-schemas.sql
--
-- Une seule transaction : tout ou rien. Ne change que des métadonnées (instantané quel que soit le volume) ;
-- index, séquences d'identité et droits suivent leur table. Le schéma eactes (API d'e-actes.app) n'est pas
-- touché ; public reste, vide. Retour arrière : 2026-12-reorg-schemas-rollback.sql.
\set ON_ERROR_STOP on
BEGIN;

-- Rien d'autre ne doit tourner (sync, api) : les verrous d'ALTER attendraient sinon derrière eux.
SET LOCAL lock_timeout = '10s';

CREATE SCHEMA alex_mcp_legi AUTHORIZATION legi;
CREATE SCHEMA alex_mcp AUTHORIZATION legi;
ALTER SCHEMA judilibre RENAME TO alex_mcp_judilibre;

ALTER TABLE public.import_run            SET SCHEMA alex_mcp;
ALTER TABLE public.search_outbox         SET SCHEMA alex_mcp;
ALTER TABLE public.search_rebuild        SET SCHEMA alex_mcp;
ALTER TABLE public.flyway_schema_history SET SCHEMA alex_mcp;

ALTER TABLE public.article        SET SCHEMA alex_mcp_legi;
ALTER TABLE public.texte_version  SET SCHEMA alex_mcp_legi;
ALTER TABLE public.texte_struct   SET SCHEMA alex_mcp_legi;
ALTER TABLE public.section_ta     SET SCHEMA alex_mcp_legi;
ALTER TABLE public.structure_item SET SCHEMA alex_mcp_legi;
ALTER TABLE public.lien           SET SCHEMA alex_mcp_legi;
ALTER TABLE public.eli_version    SET SCHEMA alex_mcp_legi;
ALTER TABLE public.eli_alias      SET SCHEMA alex_mcp_legi;
ALTER TABLE public.decision       SET SCHEMA alex_mcp_legi;
ALTER TABLE public.decision_lien  SET SCHEMA alex_mcp_legi;

ALTER VIEW public.texte_courant    SET SCHEMA alex_mcp_legi;
ALTER VIEW public.article_courant  SET SCHEMA alex_mcp_legi;
ALTER VIEW public.section_courante SET SCHEMA alex_mcp_legi;

-- V1 à V6 ont été réécrites pour les nouveaux schémas : leurs nouvelles sommes de contrôle, sinon Flyway
-- refuse de démarrer (calculées comme Flyway, vérifiées sur les anciennes valeurs de la base).
UPDATE alex_mcp.flyway_schema_history h SET checksum = v.checksum
FROM (VALUES ('1', -1047408356), ('2', -1175830072), ('3', 73393775),
             ('4', 2112740756), ('5', -1120277016), ('6', 1346558102)) v(version, checksum)
WHERE h.version = v.version;

-- Vérifications : sinon tout est annulé.
DO $$
DECLARE
    n_legi int; n_core int; n_judi int; n_pub int; n_sum int;
BEGIN
    SELECT count(*) INTO n_legi FROM pg_tables WHERE schemaname = 'alex_mcp_legi';
    SELECT count(*) INTO n_core FROM pg_tables WHERE schemaname = 'alex_mcp';
    SELECT count(*) INTO n_judi FROM pg_tables WHERE schemaname = 'alex_mcp_judilibre';
    SELECT count(*) INTO n_pub FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public';
    SELECT count(*) INTO n_sum FROM alex_mcp.flyway_schema_history
        WHERE version IN ('1', '2', '3', '4', '5', '6') AND success;
    IF n_legi <> 10 OR n_core <> 4 OR n_judi <> 11 OR n_pub <> 0 OR n_sum <> 6 THEN
        RAISE EXCEPTION 'réorganisation inattendue : legi % (10), alex_mcp % (4), judilibre % (11), public % (0), migrations % (6)',
            n_legi, n_core, n_judi, n_pub, n_sum;
    END IF;
END $$;

COMMIT;
