-- Retour arrière de 2026-12-reorg-schemas.sql : l'ancienne organisation (public, judilibre) et les anciennes
-- sommes de contrôle, pour redémarrer une image antérieure à la réorganisation (v0.7.x). Application arrêtée.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '10s';

UPDATE alex_mcp.flyway_schema_history h SET checksum = v.checksum
FROM (VALUES ('1', 1073461972), ('2', -1245382531), ('3', 870897992),
             ('4', -1761489868), ('5', 1329925453), ('6', -24376165)) v(version, checksum)
WHERE h.version = v.version;

ALTER VIEW alex_mcp_legi.texte_courant    SET SCHEMA public;
ALTER VIEW alex_mcp_legi.article_courant  SET SCHEMA public;
ALTER VIEW alex_mcp_legi.section_courante SET SCHEMA public;

ALTER TABLE alex_mcp_legi.article        SET SCHEMA public;
ALTER TABLE alex_mcp_legi.texte_version  SET SCHEMA public;
ALTER TABLE alex_mcp_legi.texte_struct   SET SCHEMA public;
ALTER TABLE alex_mcp_legi.section_ta     SET SCHEMA public;
ALTER TABLE alex_mcp_legi.structure_item SET SCHEMA public;
ALTER TABLE alex_mcp_legi.lien           SET SCHEMA public;
ALTER TABLE alex_mcp_legi.eli_version    SET SCHEMA public;
ALTER TABLE alex_mcp_legi.eli_alias      SET SCHEMA public;
ALTER TABLE alex_mcp_legi.decision       SET SCHEMA public;
ALTER TABLE alex_mcp_legi.decision_lien  SET SCHEMA public;

ALTER TABLE alex_mcp.import_run            SET SCHEMA public;
ALTER TABLE alex_mcp.search_outbox         SET SCHEMA public;
ALTER TABLE alex_mcp.search_rebuild        SET SCHEMA public;
ALTER TABLE alex_mcp.flyway_schema_history SET SCHEMA public;

ALTER SCHEMA alex_mcp_judilibre RENAME TO judilibre;
DROP SCHEMA alex_mcp_legi;
DROP SCHEMA alex_mcp;
COMMIT;
