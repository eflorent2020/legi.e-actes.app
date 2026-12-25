# LEGI data model and import pipeline

Source (measured on the full dump of 2026-11-08: 1,845,958 articles, 249,955 sections, 155,512 texts,
409,210 ELI version lists): the DILA open data `https://echanges.dila.gouv.fr/OPENDATA/LEGI/`: one full dump
(`Freemium_legi_global_YYYYMMDD-HHMMSS.tar.gz`, 1.26 GB, ~2.9 M files) and a delta every evening
(`LEGI_YYYYMMDD-HHMMSS.tar.gz`, whole documents + `liste_suppression_legi.dat`). XML grammar: the LEGI DTDs of
`DTD_LEGIFRANCE_20181017.7z` (`legi/*.dtd`); the 2026 data matches them.

## Schémas Postgres

Base `legi`, utilisateur `legi` (Postgres partagé avec l'API d'e-actes.app, qui a son propre schéma `eactes`,
son propre utilisateur, et n'est pas gérée ici).

| Schéma | Contenu | Accès depuis le code |
|---|---|---|
| `alex_mcp_legi` | Légifrance tiré des archives DILA : `article`, `texte_version`, `texte_struct`, `section_ta`, `structure_item`, `lien`, `eli_version`, `eli_alias`, `decision`, `decision_lien` (CASS, CAPP) | noms non qualifiés (`search_path`) |
| `alex_mcp_judilibre` | copie locale de JUDILIBRE (docs/JUDILIBRE-importer.md §5) | toujours qualifiés (`JudilibreTables`) : `decision` existe aussi dans `alex_mcp_legi` |
| `alex_mcp` | tables techniques : `flyway_schema_history`, `import_run`, `search_outbox`, `search_rebuild` | noms non qualifiés (`search_path`) |
| `public` | vide, gardé | — |

Le `search_path` des connexions est `alex_mcp_legi, alex_mcp` (`spring.datasource.hikari.data-source-properties.currentSchema`,
quel que soit `ALEX_MCP_DB_URL`) ; Flyway crée les trois schémas et garde son historique dans `alex_mcp`. Les noms
sont dans `fr.alex_app.mcp.Schemas`. Réorganisation de décembre 2026 (l'ancien `public` et `judilibre`) :
`deploy/oneshot/2026-12-reorg-schemas.sql`.

## Documents → tables

| Archive path (under `legi/global/code_et_TNC_*/<fond>/…/TEXT/…/<texte_dir>/`) | XML root | Table(s) |
|---|---|---|
| `texte/version/LEGITEXT….xml` | `TEXTE_VERSION` | `texte_version` (+ `lien`) |
| `texte/struct/LEGITEXT….xml` | `TEXTELR` | `texte_struct` (+ `structure_item`) |
| `section_ta/…/LEGISCTA….xml` | `SECTION_TA` | `section_ta` (+ `structure_item`) |
| `article/…/LEGIARTI….xml` | `ARTICLE` | `article` (+ `lien`) |
| `legi/global/eli/…/versions.xml` | `VERSIONS` (`ID` for a JO issue, `/eli/jo/<y>/<m>/<d>`) | `eli_version` |
| `legi/global/eli/<nature>/<y>/<m>/<d>/<num>` (symbolic link → NOR) | – | `eli_alias` |

- One row per file, keyed like its path: `(id, fond, texte_dir)`. `fond` is the branch
  (`code_en_vigueur`, `code_non_vigueur`, `TNC_en_vigueur`, `TNC_non_vigueur`), `texte_dir` the TEXT folder.
- Repeated or nested elements that are always read with their document are `jsonb`: `versions` (every version
  of an article / text), `contexte` (the text and the section titles above an article or a section).
  Lists that are queried on their own are tables: `structure_item` (table of contents, in order), `lien`
  (citations, modifications… with a reverse index on the target).
- HTML (`CONTENU`) is stored verbatim (`<br/>`, tables…), lz4-compressed.
- `2999-01-01` (DILA's "no end") is kept as is.
- Schema: `backend/src/main/resources/db/migration/V1__legi_schema.sql` (Flyway, applied at API/importer start), in `alex_mcp_legi` (see above).

## CAPP + CASS (jurisprudence judiciaire)

`https://echanges.dila.gouv.fr/OPENDATA/CAPP/` (courts of appeal, full dump 292 MB) and
`…/CASS/` (Cour de cassation, 264 MB), each with evening deltas (`CAPP_*`, `CASS_*`). Documents are
`TEXTE_JURI_JUDI` files at `[<delta>/juri/]<fond>/global/[<branche>/]JURI/TEXT/…/JURITEXT….xml`
(the full dumps have no `juri/` prefix; the Cour de cassation also ships chamber branches such as
`cass/global/civile/…`):

| XML | Table |
|---|---|
| `META_JURI` + `META_JURI_JUDI` (titre, date_dec, juridiction, numero, solution, formation, parties, rapporteur…) + `BLOC_TEXTUEL` + `SOMMAIRE` (jsonb) + `CITATION_JP` | `decision` (one row per file, keyed `(id, fond='capp'|'cass', texte_dir='global'|'civile'|…)`) |
| `LIENS` | `decision_lien` (own table: a FULL re-import of one dataset never touches the other's links) |

A decision is a single-version document — no chronicle, versions or STRUCTURE — so the LEGI text/article
model does not fit it. `import_run.dataset` (`LEGI`/`CAPP`/`CASS`, V3 migration) keeps one chronology per
dataset; a FULL of one jurisprudence dataset deletes only its own fond's rows. A few JURITEXT ids ship
twice (measured 2026-12-20: 13 of 219,804 — the same decision under `cass/global` and its chamber branch,
as two different editions), so the search documents and the outbox are keyed `fond:texte_dir:id`.
Search: the shared `<prefix>_decisions` index (titre, juridiction, solution, sommaire, contenu, …).

## What the real dump taught us (full dump of 2026-11-08)

| Fact | Handling |
|---|---|
| 15,542 documents shipped twice: 99 % a `TNC_en_vigueur` copy next to a `TNC_non_vigueur` one, and they differ (the `en_vigueur` copy says `ABROGE_DIFF`, the other `ABROGE`, abrogation date passed); 42 twice in the same branch under two texts | every copy kept (key includes `fond`, `texte_dir`); views `texte_courant`, `article_courant`, `section_courante` give one per id: the copy whose text was modified last, then the `*_non_vigueur` one, then `texte_dir` |
| `eli/` tree: 415 k `versions.xml` + symbolic links (alias by number → NOR) | `eli_version`, `eli_alias` (for the ELI endpoints) |
| 108 empty `versions.xml` | no rows, not an error |
| 5,801 `eli/jo/<y>/<m>/<d>/versions.xml` hold only `<ID>JORFCONT…</ID>` (a JO issue), not in the DTD | one `eli_version` row |
| title nesting up to 12 levels (`TM` in `TM`) | `contexte.tm` is a list of levels, any depth |
| the largest article body is 2.9 MB of HTML | lz4 TOAST; no size limit in the pipeline |
| no DOCTYPE, only numeric character references | StAX without DTD |

## Import

`backend/src/main/java/fr/alex_app/mcp/importer/` (same image as the API, command mode):

1. The `.tar.gz` is streamed (never extracted). Parser threads (`ALEX_MCP_IMPORT_THREADS`, default 4) turn each
   document into rows; one writer thread sends them with `COPY` (8 MB batches).
2. **Full**: one transaction: empty the dataset's tables (`TRUNCATE` for LEGI; `decision`/`decision_lien` for
   CAPP), drop their secondary indexes, `COPY` into them, recreate the indexes, commit, `ANALYZE`. The API
   keeps reading the previous data until the commit; the other dataset is untouched.
3. **Delta**: `COPY` into temporary staging tables, then in one transaction: deletions of the listed files,
   each staged document replaces its copy (children follow), touched ids queued in `search_outbox`.
4. `import_run` records every archive with its `dataset` (`DONE` ones are never applied twice; a `FAILED` one
   is retried).
   An unparseable document is skipped and listed in `import_run.error` instead of blocking the nightly run.
5. Elasticsearch is fed from Postgres (never from XML): after a full import, that dataset's indices
   (`legi_articles` + `legi_textes`, or `legi_decisions`) are rebuilt into new indices swapped behind the
   aliases; after a delta, only the outbox ids are re-indexed.
   French analyzer (elision, ASCII folding, light French stemmer) + `.exact` sub-fields.

Commands (`docker compose run --rm importer <command>`): `sync [legi|capp]…` (what the nightly timer runs:
every named dataset — by default all of them — full dump if none was imported yet, then the deltas newer than
its last imported archive, then Elasticsearch; a failing dataset does not stop the others but fails the
command), `import <archive>…`, `reimport [legi|capp]…` (fresh full re-import from the archives on disk, see
DEPLOY.md), `reindex`, `search-sync`. Archives are kept in `$ALEX_MCP_DATA_DIR/dila/` to replay.
A rebuild reads Postgres in keyset chunks of 5000 and records each acknowledged chunk in `search_rebuild`
(`kind`, `index_name`, `started_at`, `last_key`, `docs`, `status`): an interrupted rebuild resumes in the same
index. `search_outbox.enqueued_at` defaults to `clock_timestamp()` (time of the write, not of its transaction).
