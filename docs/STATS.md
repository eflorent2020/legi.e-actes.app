# API de statistiques de la plateforme (conception)

Proposition du 2026-12-27. Chiffres **mesurés en production le 2026-12-27** (SSH poney, requêtes en lecture
seule, mode `shadow`, index ES actif).

**Décision du 2026-12-27** : un **seul endpoint** `GET /stats` avec **toutes** les statistiques (ventilations
comprises), mis en cache ; **une date de dernière mise à jour par bloc** (§4) ; **cache HTTP de 24 h**
(`max-age=86400`). Reste à trancher : §12.

## 1. Constat

Les chiffres du site sont codés en dur dans le frontend (`content/site.ts` : `NUMBERS`, `content/sources.ts`,
prose de `index.page.ts`) et datent du dump complet du 2026-11-08 (docs/DATAMODEL.md). Ils dérivent :

| Chiffre | Affiché aujourd'hui | Mesuré en production (2026-12-27) |
|---|---|---|
| Articles de codes et de textes | 1 845 958 | **1 856 641** éditions (1 842 364 articles « courants ») |
| Lois, ordonnances, décrets, arrêtés | 155 512 | **156 751** éditions (155 880 textes courants) |
| Arrêts sélectionnés (CASS + CAPP) | 219 804 | **219 804** éditions (219 791 id distincts) — stable |
| Décisions dans Judilibre | 1 300 000 (annoncé) | **2 304 623** (contrôle distant = copie locale, écart nul) |

But : une API de statistiques **publique, cacheable, sourcée et datée** qui nourrit le site (accueil, page
Sources) et des tiers avec les vrais volumes : articles, textes et **codes** Légifrance, décisions CASS/CAPP,
décisions Judilibre. Hors périmètre : statistiques de requêtes (non reproductibles, cf. `LocalStats`), usage
par compte, suivi de quota et alertes (déjà dans `/judilibre-copie/status`, protégée).

## 2. Principes

1. **Postgres = source de vérité.** Les compteurs LEGI/CAPP/CASS sont des `COUNT` SQL, pas des comptes ES
   (l'index est dérivé ; à titre de contrôle il indexe `article_courant`/`texte_courant`, pas les éditions
   brutes — les deux règles coexistent, §5).
2. **Zéro appel PISTE par requête.** Le quota est partagé (import, proxy, outils MCP). Judilibre se lit dans
   `stats_snapshot` (dernier contrôle distant) ou dans la copie locale, jamais en appelant l'API officielle
   depuis `/stats` (§6).
3. **Hors contrat.** `/judilibre/stats` reste le contrat JUDILIBRE (docs/JUDILIBRE-importer.md §11 : on n'y
   mélange pas nos données). `/stats` est une route plateforme, comme `/judilibre-copie/status` — mais
   **publique** : elle n'expose que des compteurs agrégés publics (ni quota, ni pauses, ni alertes).
4. **Règles de comptage explicites** (§5) : éditions brutes vs vues `*_courant` vs id distincts ;
   `to_be_deleted`. Chaque chiffre a une règle écrite et une fraîcheur.
5. **Les données changent une fois par jour** (sync nocturne) → cache recalculé uniquement quand un import
   arrive, ETag/304, `Cache-Control` (§7).
6. **Frontend : repli statique.** Les valeurs actuelles restent dans le contenu (prérendu, SEO, secours) ;
   le navigateur les remplace par les valeurs mesurées (pattern `ui/api-status.ts`).

## 3. Route unique

| Route | Contenu | Auth |
|---|---|---|
| `GET /stats` | **Toutes** les statistiques plateforme : totaux, codes, ventilations (nature, fond, juridiction), dates de mise à jour par bloc | publique |
| `GET /judilibre/stats` | Contrat JUDILIBRE (juridiction, année, chambre…) — **existante, inchangée**, hors périmètre | publique |

Un seul endpoint, une seule réponse, une seule entrée de cache : pas de routes de détail séparées. Les
ventilations utiles (par nature, par fond, par juridiction) sont dans la réponse ; les ventilations fines du
contrat JUDILIBRE (année, chambre, formation…) restent sur `/judilibre/stats`, qui n'est pas notre API.

- Pas d'ajout à `alex.alex_mcp.auth.protect` ; le CORS existant (`CorsConfig`, `/**`) couvre le site ;
  OPTIONS reste ouvert. `@Profile("!importer")` comme la route de statut.
- `RootController` : ajouter `"stats": "/stats"` à la bannière.
- Pas dans `openapi/` (hors contrat, comme `/judilibre-copie/status`) : documentée ici + README + DEPLOY.md.
  Option phase 3 : un troisième groupe springdoc « plateforme ».

## 4. `GET /stats` — réponse

Exemple avec les valeurs **réellement mesurées** le 2026-12-27 :

```json
{
  "genere_le": "2026-12-27T18:00:00Z",
  "legifrance": {
    "articles": 1856641,
    "articles_courants": 1842364,
    "textes": 156751,
    "textes_courants": 155880,
    "codes": 111,
    "codes_en_vigueur": 79,
    "sections": 250950,
    "listes_versions": 415011,
    "par_nature": {
      "ARRETE": 93010, "DECRET": 57211, "LOI": 3728, "ORDONNANCE": 1493,
      "LOI_ORGANIQUE": 112, "CODE": 111, "DELIBERATION": 61, "DECISION": 30,
      "ACCORD_FONCTION_PUBLIQUE": 33, "DECRET_LOI": 33, "AVIS": 31, "LOI_CONSTIT": 19,
      "CONSTITUTION": 3, "DECLARATION": 1, "CONVENTION": 1, "CIRCULAIRE": 1, "SANS_NATURE": 2
    },
    "dernier_import": "2026-12-26T22:49:50Z"
  },
  "jurisprudence": {
    "decisions": 219804,
    "decisions_distinctes": 219791,
    "cass": { "decisions": 146754, "dernier_import": "2026-12-20T11:02:31Z" },
    "capp": { "decisions": 73050, "dernier_import": "2026-12-21T22:49:31Z" }
  },
  "judilibre": {
    "decisions": 2304623,
    "par_juridiction": { "cc": 572753, "ca": 668940, "tj": 826547, "tcom": 233893, "cph": 2490 },
    "source": "controle_distant",
    "date_reference": "2026-12-26T23:10:43Z"
  }
}
```

| Champ | Sémantique |
|---|---|
| `genere_le` | date de génération du cache (pas un import) |
| `legifrance.articles` / `textes` | **toutes les éditions** (règle annoncée par le site : « avec toutes leurs versions »), doublons de livraison compris |
| `legifrance.articles_courants` / `textes_courants` | un par id (vues `article_courant` / `texte_courant`) : ce que la recherche sert |
| `legifrance.codes` | textes de nature `CODE`, un par id (courant) ; `codes_en_vigueur` : fond `code_en_vigueur` |
| `legifrance.sections` | sections (`section_ta`) |
| `legifrance.listes_versions` | listes de versions ELI (`eli_version`) |
| `legifrance.dernier_import` | dernier `import_run` LEGI `DONE` |
| `legifrance.par_nature` | textes **courants** par nature (un par id) ; somme = `textes_courants` ; les 2 textes sans nature → clé `SANS_NATURE` |
| `jurisprudence.decisions` | éditions CASS + CAPP (`decision`) ; `decisions_distinctes` : id uniques (13 JURITEXT cass en double édition) |
| `jurisprudence.cass` / `.capp` | compte par fond, **chacun avec son `dernier_import`** |
| `judilibre.decisions` | §6 ; `null` si ni contrôle ni copie disponibles (le frontend retombe sur son chiffre statique) |
| `judilibre.source` | `controle_distant` (chiffres officiels du dernier contrôle `/stats`) ou `copie_locale` |
| `judilibre.date_reference` | date du contrôle (`checked_at`) ou de la dernière synchro (`last_delta_ok_at`) |

### Date de mise à jour par bloc

| Bloc | Champ | Source | Valeur mesurée |
|---|---|---|---|
| `legifrance` | `dernier_import` | dernier `import_run` LEGI `DONE` | 2026-12-26T22:49:50Z |
| `jurisprudence.cass` | `dernier_import` | dernier `import_run` CASS `DONE` | 2026-12-20T11:02:31Z |
| `jurisprudence.capp` | `dernier_import` | dernier `import_run` CAPP `DONE` | 2026-12-21T22:49:31Z |
| `judilibre` | `date_reference` (+ `source`) | `checked_at` du contrôle (live/shadow) ou `last_delta_ok_at` (local) | 2026-12-26T23:10:43Z |

Granularité = le **jeu de données** : un import est une transaction, donc tous les compteurs LEGI (articles,
textes, codes, sections, `par_nature`) partagent la même date — une date par compteur serait redondante.
CASS et CAPP sont deux jeux distincts : deux dates, qui diffèrent en pratique. Pour Judilibre,
`date_reference` est la date à laquelle le chiffre a été vérifié (contrôle distant) ou synchronisé (copie) ;
`source` dit lequel. `genere_le` (racine) est la date de génération du cache, distincte des imports.

Clés en français, cohérentes avec `/judilibre-copie/status` (`copie`, `derniere_synchro`, `controle`…).
En-têtes : `Cache-Control: public, max-age=86400` (24 h), `ETag`, `Last-Modified` ; requête conditionnelle → `304`.
`503` seulement si Postgres est injoignable (readiness déjà DOWN) ; un bloc judilibre absent n'empêche pas
le reste de la réponse.

## 5. Règles de comptage (mesurées le 2026-12-27)

| Métrique | Règle | SQL | Valeur |
|---|---|---|---|
| `articles` | toutes les éditions (≈ 15 k documents livrés en double dans deux fonds, cf. DATAMODEL) | `count(*) FROM article` | 1 856 641 |
| `articles_courants` | un par id, copie retenue par la vue | `count(*) FROM article_courant` | 1 842 364 |
| `textes` | toutes les éditions | `count(*) FROM texte_version` | 156 751 |
| `textes_courants` | un par id | `count(*) FROM texte_courant` | 155 880 |
| `codes` | nature `CODE`, un par id | `count(*) FROM texte_courant WHERE nature = 'CODE'` | 111 |
| `codes_en_vigueur` | idem, fond `code_en_vigueur` | `… AND fond = 'code_en_vigueur'` | 79 |
| `sections` | toutes | `count(*) FROM section_ta` | 250 950 |
| `listes_versions` | listes de versions ELI | `count(*) FROM eli_version` | 415 011 |
| `par_nature` | textes **courants** par nature ; nature absente → `SANS_NATURE` | `GROUP BY nature` sur `texte_courant` | somme 155 880 (17 natures) |
| `jurisprudence.decisions` | éditions CASS + CAPP | `count(*) FROM decision` | 219 804 |
| `jurisprudence.decisions_distinctes` | id uniques (13 JURITEXT cass livrés en deux éditions : `global` + chambre) | `count(DISTINCT id) FROM decision` | 219 791 |
| `judilibre.decisions` | §6 | snapshot ou copie | 2 304 623 |

Une seule passe SQL (un `JdbcTemplate`, une connexion) produit tout : totaux LEGI + jurisprudence,
`par_nature` (`GROUP BY nature`, index `texte_version_nature_idx`), comptes par fond, id distincts et
marqueurs de fraîcheur par jeu de données. `COUNT(*)` sur ≈ 1,9 M puis 2,3 M lignes : quelques centaines de
ms, **au plus une fois par jour** (§7). Pas de nouvelle table en phase 1, pas de modification de l'importeur.

Ventilation par nature : 17 natures mesurées (table complète en annexe), somme = `textes_courants`
(155 880), dont 2 textes sans nature (`SANS_NATURE`). Contrôle ES (dérivé, pas la source) :
`legi_articles` 1 842 364, `legi_textes` 155 880, `legi_decisions` 219 804, `legi_judilibre` 2 304 623.

## 6. Judilibre : le chiffre de la source qui répond

| Mode (`ALEX_MCP_JUDILIBRE_BACKEND`) | `decisions` | `source` | `date_reference` |
|---|---|---|---|
| `live` / `shadow` | somme des `remote_count` du **dernier contrôle** `stats_snapshot` par juridiction | `controle_distant` | `checked_at` du contrôle |
| `local` | `count(*) FROM alex_mcp_judilibre.decision` (+ `GROUP BY jurisdiction`), règle `to_be_deleted` identique aux contrôles (`check.count-to-be-deleted`) | `copie_locale` | `sync_state.last_delta_ok_at` |
| ni contrôle ni copie | `null` (bloc présent, champs nuls) | `indisponible` | `null` |

- `par_juridiction` toujours fourni (cc, ca, tj, tcom, cph) : somme par juridiction du snapshot, ou
  `GROUP BY` de la copie.
- **Aucun appel PISTE depuis l'API** : les contrôles restent le travail de l'importeur
  (docs/JUDILIBRE-importer.md §9), avec son budget. En pratique le contrôle suit chaque delta nocturne
  (`last_check_at` = 2026-12-26 23:10:43, juste après `last_delta_ok_at` = 23:10:20) : le chiffre a au plus
  ~24 h de retard, et il est **daté** dans la réponse.
- Mesure du jour : contrôle distant = copie locale = **2 304 623**, écart nul sur les cinq juridictions
  (cc 572 753, ca 668 940, tj 826 547, tcom 233 893, cph 2 490 ; `to_be_deleted` : 0).
- En `local` avec copie en retard (> `max-staleness`), `/judilibre/**` se replie sur le live, mais `/stats`
  continue d'afficher le chiffre de la copie **avec sa date** : la route décrit les données de la
  plateforme, pas le routage ; l'état du routage se lit dans `/judilibre-copie/status` (protégée).
- Le chiffre affiché sur le site passera de « 1 300 000 » (annoncé) à ≈ 2,3 M (mesuré) : décision §12.

## 7. Fraîcheur, cache, coût

**Marqueurs** (une petite requête SQL par requête HTTP, tables minuscules) :

```sql
SELECT dataset, max(finished_at) FROM import_run WHERE status = 'DONE' GROUP BY dataset;  -- LEGI/CAPP/CASS
SELECT last_delta_ok_at FROM alex_mcp_judilibre.sync_state;
SELECT max(checked_at) FROM alex_mcp_judilibre.stats_snapshot;
```

**Cache mémoire** (`StatsService`) : les compteurs ne sont recalculés que si un marqueur change — c'est-à-
dire après un import nocturne. Single-flight (un seul calcul à la fois ; threads virtuels, pas de pool
dédié). L'importeur est un processus séparé : il n'a rien à invalider, les marqueurs font le travail. Pas
de tâche de fond, pas de table en phase 1 ; **une seule entrée de cache** pour toute la réponse.

**HTTP** : `ETag` = hash stable des marqueurs ; `Last-Modified` = marqueur le plus récent ;
`Cache-Control: public, max-age=86400` (24 h). Les requêtes conditionnelles (`If-None-Match`) reçoivent `304` sans
recalcul. Le navigateur (et tout reverse proxy) peut mettre en cache ; l'edge Caddy n'a rien à changer.

**Dégradation** : ES en panne → aucun impact (Postgres seul) ; Postgres en panne → `503` ; judilibre sans
contrôle ni copie → bloc `null`, le reste est servi.

**Observation** : l'API rend visible la fraîcheur par jeu de données — à la mesure, CAPP (2026-12-21) et
CASS (2026-12-20) sont en retrait sur LEGI (2026-12-26). À vérifier côté sync nocturne (hors périmètre de
cette conception, mais exactement le genre d'écart que `/stats` rendra visible).

## 8. Phase 2 — historique (les détails sont déjà dans `/stats`)

Les ventilations (nature, fond, juridiction) font partie de la réponse unique dès la phase 1. Il reste :

- **Historique** (optionnel) : migration `V7__stats_daily.sql` —
  `alex_mcp.stats_daily(day date, dataset text, metric text, value bigint, PRIMARY KEY (day, dataset, metric))`.
  L'API upsert les valeurs du jour à chaque recalcul (dernière valeur du jour gagnante) : courbes de
  croissance (« +10 683 articles depuis le 8 novembre ») sans toucher à l'importeur.
- Ventilations supplémentaires si besoin (état des textes, année de publication `date_publi`,
  solution/formation des arrêts) : ajoutées **dans la même réponse**, pas de nouvelle route.

## 9. Frontend

- **`StatsStore`** (injectable, signals), sur le modèle de `ui/api-status.ts` : `afterNextRender` (jamais au
  prérendu), `/config.json` → `apiUrl` → `GET /stats` ; un seul fetch par session, partagé par les pages.
- Formatage : `Intl.NumberFormat('fr-FR')` → espaces insécables fines, typographie identique à l'actuelle
  (« 1 856 641 »).
- `content/site.ts` (`NUMBERS`) et `content/sources.ts` portent labels, notes et **valeurs de repli = chiffres
  mesurés en production** (actualisés périodiquement). Erreur ou absence de l'API → ces chiffres statiques ;
  le HTML prérendu les conserve (SEO, pas de layout shift). Les constantes éditoriales (paramètres de
  recherche, TTL du cache, taille des dumps, chambres / cours d'appel) restent statiques : ce ne sont pas des
  compteurs de données (les distincts SQL donneraient 37 cours d'appel / 7 chambres, pas les 36 / 6 éditoriaux).
- Bindings : bloc stats de `index.page.ts` (+ la prose « 1 845 958 articles »), chiffres par source de
  `sources.page.ts`.
- Note Judilibre adaptée à `source` : « base officielle, contrôle du 26/12/2026 » (`controle_distant`) ou
  « copie locale synchronisée chaque nuit » (`copie_locale`).

## 10. Backend — implémentation

Nouveau paquet `fr.alex_app.mcp.stats` :

| Classe | Rôle |
|---|---|
| `StatsController` | `GET /stats`, en-têtes cache/ETag/304, public, `@Profile("!importer")` |
| `StatsService` | marqueurs + cache single-flight + passe SQL unique (totaux, `par_nature`, comptes et dates par fond, id distincts ; `JdbcTemplate`, `search_path` `alex_mcp_legi, alex_mcp`) |
| `JudilibreStats` | choix selon `JudilibreModeConfig.Routing` ; lit `stats_snapshot` / `sync_state` / `decision` (toujours qualifiés, `JudilibreTables`) |
| `StatsConfig` | beans `JudilibreStats` (mode via `Routing.backend()`) et `StatsService` (`Clock.systemUTC()`), `@Profile("!importer")` |

Réutilisé : `JudilibreModeConfig`, `JudilibreTables`, `Schemas`, Jackson 3 (`tools.jackson`) — aucune
dépendance nouvelle. Configuration : rien de requis ; optionnel `alex.alex_mcp.stats.max-age` (défaut 86400, 24 h).
Docs : ce fichier, README (table des docs), DEPLOY.md (route + smoke), bannière `RootController`.

## 11. Tests

- `StatsServiceTest` : Testcontainers `postgres:19.0-alpine` + Flyway, données insérées en SQL (comptes exacts
  et déterministes, doublons de livraison compris) → compte exact par règle (§5), somme `par_nature` =
  `textes_courants`, `dernier_import` par fond (CASS ≠ CAPP), recalcul quand un nouvel `import_run` `DONE`
  arrive, ETag stable entre deux imports.
- `JudilibreStatsTest` : live/shadow → snapshot ; local → copie ; rien → `null` ; règle `to_be_deleted`.
- `StatsControllerTest` (modèle `McpAuthWebTest`) : `200` sans jeton, `Cache-Control`/`ETag`, `304` sur
  `If-None-Match`, preflight CORS, bloc judilibre `null` servi quand même.
- Frontend : spec repli (API injoignable → `NUMBERS` statiques) + formatage fr-FR.
- `scripts/ci_smoke.sh` : `curl /stats` → `articles`/`textes`/`codes`/`decisions` > 0, bloc judilibre
  présent, second appel avec `If-None-Match` → `304`.

## 12. Phases et décisions

**Décisions prises (2026-12-27)** :
- **Un seul endpoint** `GET /stats` avec toutes les statistiques (ventilations comprises), mis en cache ;
  route à la racine (libre aujourd'hui).
- **Une date de mise à jour par bloc** : `dernier_import` LEGI, `dernier_import` par fond CASS/CAPP,
  `date_reference` + `source` Judilibre (§4).
- **Cache HTTP de 24 h** (`Cache-Control: public, max-age=86400`) ; le cache mémoire reste piloté par les
  marqueurs d'import (§7), pas par une TTL.

**Phase 1** — `GET /stats` complet (totaux, codes, `par_nature`, `par_juridiction`, dates par bloc) +
cache/ETag + frontend (accueil, Sources) avec repli + tests + docs.
**Phase 2** — historique `stats_daily` + courbes de croissance ; ventilations supplémentaires dans la même
réponse si besoin.
**Phase 3 (optionnel)** — outil MCP `statistiques` (même service, texte français formaté, protégé comme les
autres outils), groupe springdoc « plateforme », page publique de statistiques.

**Reste à trancher** (recommandation en premier) :

1. **Chiffre Judilibre** : afficher le mesuré (2 304 623, note honnête et datée) — plutôt que garder
   « 1 300 000 » annoncé. Plus juste, et plus impressionnant.
2. **Règle articles/textes de l'accueil** : éditions brutes (continuité avec « avec toutes leurs versions ») ;
   les compteurs courants sont aussi dans la réponse si on préfère afficher « ce que la recherche sert ».
3. **Codes** : exposer les deux (111 au total, 79 en vigueur) ; l'accueil peut titrer « 79 codes en vigueur ».
4. **Clés en français** (cohérence avec `/judilibre-copie/status`) — plutôt qu'anglaises.
5. **Historique** (phase 2) : à confirmer si les courbes de croissance ont de la valeur pour le site.

## Annexe — mesures du 2026-12-27 (production, lecture seule)

| Mesure | Valeur |
|---|---|
| `article` / `article_courant` | 1 856 641 / 1 842 364 |
| `texte_version` / `texte_courant` | 156 751 / 155 880 |
| `section_ta` / `eli_version` | 250 950 / 415 011 |
| Codes (nature `CODE`, courant) | 111 dont 79 fond `code_en_vigueur` |
| Textes courants par nature | 17 natures, table complète ci-dessous ; somme 155 880 |
| `decision` capp / cass | 73 050 / 146 754 éditions (146 741 id distincts) |
| Derniers imports `DONE` | LEGI 2026-12-26 22:49:50 UTC · CAPP 2026-12-21 22:49:31 · CASS 2026-12-20 11:02:31 |
| Copie Judilibre | 2 304 623 (tj 826 547 · ca 668 940 · cc 572 753 · tcom 233 893 · cph 2 490 ; `to_be_deleted` 0) |
| `sync_state` | delta OK 2026-12-26 23:10:20 UTC · contrôle 23:10:43 |
| Dernier contrôle `/stats` | distant = local sur les 5 juridictions, écart nul |
| ES (contrôle) | `legi_articles` 1 842 364 · `legi_textes` 155 880 · `legi_decisions` 219 804 · `legi_judilibre` 2 304 623 |
| Mode production | `ALEX_MCP_JUDILIBRE_BACKEND=shadow`, `ALEX_MCP_JUDILIBRE_INDEX=true` |

Ventilation complète par nature (textes courants / éditions brutes) :

| Nature | Courant | Brut |
|---|---|---|
| ARRETE | 93 010 | 93 685 |
| DECRET | 57 211 | 57 399 |
| LOI | 3 728 | 3 730 |
| ORDONNANCE | 1 493 | 1 495 |
| LOI_ORGANIQUE | 112 | 112 |
| CODE | 111 | 111 |
| DELIBERATION | 61 | 61 |
| DECISION | 30 | 34 |
| ACCORD_FONCTION_PUBLIQUE | 33 | 33 |
| DECRET_LOI | 33 | 33 |
| AVIS | 31 | 31 |
| LOI_CONSTIT | 19 | 19 |
| CONSTITUTION | 3 | 3 |
| (sans nature) | 2 | 2 |
| DECLARATION | 1 | 1 |
| CONVENTION | 1 | 1 |
| CIRCULAIRE | 1 | 1 |
| **Total** | **155 880** | **156 751** |
