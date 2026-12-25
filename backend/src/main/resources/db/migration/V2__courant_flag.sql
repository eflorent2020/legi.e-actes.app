-- The current copy of each document becomes a stored flag instead of a DISTINCT ON view: the views could not
-- use an index for anything but the id (a lookup by text scanned the 1.8M articles). The importer maintains
-- it (ArchiveImporter.refreshCourant): new rows are current; ids with several copies are ranked with the same
-- rule as before (text modified last, then the *_non_vigueur copy, then texte_dir).

-- Schémas (docs/DATAMODEL.md) : tables Légifrance dans alex_mcp_legi, tables techniques dans alex_mcp.
SET LOCAL search_path TO alex_mcp_legi, alex_mcp;

ALTER TABLE texte_version ADD COLUMN courant boolean NOT NULL DEFAULT true;
ALTER TABLE texte_struct  ADD COLUMN courant boolean NOT NULL DEFAULT true;
ALTER TABLE section_ta    ADD COLUMN courant boolean NOT NULL DEFAULT true;
ALTER TABLE article       ADD COLUMN courant boolean NOT NULL DEFAULT true;

DROP VIEW texte_courant;
DROP VIEW article_courant;
DROP VIEW section_courante;

-- Rank the copies of the ids present several times (the same rule the views applied).
WITH modif AS (SELECT texte_dir, fond, max(derniere_modification) AS modif FROM texte_version GROUP BY 1, 2),
r AS (SELECT t.id, t.fond, t.texte_dir, row_number() OVER (PARTITION BY t.id
          ORDER BY t.derniere_modification DESC NULLS LAST, (t.fond LIKE '%non_vigueur') DESC, t.texte_dir DESC) = 1 AS cur
      FROM texte_version t WHERE t.id IN (SELECT id FROM texte_version GROUP BY id HAVING count(*) > 1))
UPDATE texte_version x SET courant = r.cur FROM r
WHERE x.id = r.id AND x.fond = r.fond AND x.texte_dir = r.texte_dir AND x.courant <> r.cur;

WITH modif AS (SELECT texte_dir, fond, max(derniere_modification) AS modif FROM texte_version GROUP BY 1, 2),
r AS (SELECT t.id, t.fond, t.texte_dir, row_number() OVER (PARTITION BY t.id
          ORDER BY m.modif DESC NULLS LAST, (t.fond LIKE '%non_vigueur') DESC, t.texte_dir DESC) = 1 AS cur
      FROM texte_struct t LEFT JOIN modif m ON m.texte_dir = t.texte_dir AND m.fond = t.fond
      WHERE t.id IN (SELECT id FROM texte_struct GROUP BY id HAVING count(*) > 1))
UPDATE texte_struct x SET courant = r.cur FROM r
WHERE x.id = r.id AND x.fond = r.fond AND x.texte_dir = r.texte_dir AND x.courant <> r.cur;

WITH modif AS (SELECT texte_dir, fond, max(derniere_modification) AS modif FROM texte_version GROUP BY 1, 2),
r AS (SELECT t.id, t.fond, t.texte_dir, row_number() OVER (PARTITION BY t.id
          ORDER BY m.modif DESC NULLS LAST, (t.fond LIKE '%non_vigueur') DESC, t.texte_dir DESC) = 1 AS cur
      FROM section_ta t LEFT JOIN modif m ON m.texte_dir = t.texte_dir AND m.fond = t.fond
      WHERE t.id IN (SELECT id FROM section_ta GROUP BY id HAVING count(*) > 1))
UPDATE section_ta x SET courant = r.cur FROM r
WHERE x.id = r.id AND x.fond = r.fond AND x.texte_dir = r.texte_dir AND x.courant <> r.cur;

WITH modif AS (SELECT texte_dir, fond, max(derniere_modification) AS modif FROM texte_version GROUP BY 1, 2),
r AS (SELECT t.id, t.fond, t.texte_dir, row_number() OVER (PARTITION BY t.id
          ORDER BY m.modif DESC NULLS LAST, (t.fond LIKE '%non_vigueur') DESC, t.texte_dir DESC) = 1 AS cur
      FROM article t LEFT JOIN modif m ON m.texte_dir = t.texte_dir AND m.fond = t.fond
      WHERE t.id IN (SELECT id FROM article GROUP BY id HAVING count(*) > 1))
UPDATE article x SET courant = r.cur FROM r
WHERE x.id = r.id AND x.fond = r.fond AND x.texte_dir = r.texte_dir AND x.courant <> r.cur;

-- Lookups of the current copies.
CREATE INDEX texte_version_courant_cid_idx ON texte_version (cid) WHERE courant;
CREATE INDEX texte_version_courant_id_idx ON texte_version (id) WHERE courant;
CREATE INDEX texte_struct_courant_cid_idx ON texte_struct (cid) WHERE courant;
CREATE INDEX section_ta_courant_id_idx ON section_ta (id) WHERE courant;
CREATE INDEX article_courant_id_idx ON article (id) WHERE courant;
CREATE INDEX article_courant_texte_idx ON article (texte_cid, num) WHERE courant;

CREATE VIEW texte_courant AS SELECT * FROM texte_version WHERE courant;
CREATE VIEW article_courant AS SELECT * FROM article WHERE courant;
CREATE VIEW section_courante AS SELECT * FROM section_ta WHERE courant;
