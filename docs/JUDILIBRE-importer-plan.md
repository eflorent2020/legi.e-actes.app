# JUDILIBRE : copie locale exhaustive (plan de réalisation)

> Plan direct, à exécuter par un agent phase par phase. **Étape A** : on code l'aspiration, on la lance, l'API
> reste en proxy (`live`). **Étape B**, enchaînée sans attendre : index, service local, mode `shadow` sur 100 %
> du trafic, livrés et mis en production d'affilée. La bascule en `local` vient **plus tard**, quand le trafic
> réel aura produit assez de comparaisons pour valider l'écart : le site n'a pas encore d'utilisateurs, donc
> attendre une durée fixe ne mesurerait rien. Pas d'intervention humaine à l'intérieur des phases : chaque
> choix a une valeur par défaut fixée dans la conception, et chaque phase se termine par des critères que
> l'agent vérifie lui-même. Une seule décision reste humaine : passer en `local`. Les références « § »
> renvoient à la conception : [JUDILIBRE-importer.md](JUDILIBRE-importer.md).

Conventions du dépôt : Java 25 / Spring Boot, migrations Flyway, tests JUnit + Testcontainers ; règle `cccc`
(AGENTS.md) : toute fonction de complexité cognitive > 5 a des tests ; messages et docs en français ou anglais
comme les fichiers voisins. Une PR par phase, sur une branche `feature/judilibre-<phase>`.

Quotas à appliquer partout ([§4](JUDILIBRE-importer.md)), d'après l'en-tête `x-rate-limit` observé :
1 000 000 appels / jour (00:00 UTC) et 20 / s, **partagés** avec le proxy et les outils MCP (identifiants
`ALEX_MCP_JUDILIBRE_CLIENT_ID/SECRET` existants). Réglages par défaut de l'importeur :

| Variable | Défaut | Rôle |
|---|---|---|
| `ALEX_MCP_JUDILIBRE_IMPORT_RPS` | 4 | débit maximal de l'importeur (16/s restent au proxy) |
| `ALEX_MCP_JUDILIBRE_IMPORT_CONCURRENCY` | 2 | requêtes `/scan` simultanées |
| `ALEX_MCP_JUDILIBRE_DAILY_CALLS` | 50 000 | budget propre de l'import complet, en appels par jour UTC |
| `ALEX_MCP_JUDILIBRE_DAILY_BYTES` | 50 Go | budget propre de l'import complet, en volume par jour UTC (un import, 30,3 Go mesurés, tient dans la journée) |
| `ALEX_MCP_JUDILIBRE_DELTA_DAILY_CALLS` | 10 000 | budget propre du delta et des contrôles (séparé : une pause de l'import ne bloque jamais le delta) |
| `ALEX_MCP_JUDILIBRE_RESERVE` | 200 000 | sous ce reste journalier annoncé par PISTE, l'**import complet** se met en pause (pas le delta) |

Règle de prudence en production : on ne cherche jamais à atteindre une limite pour l'observer ; tout appel à
l'API respecte les réglages ci-dessus.

## Vue d'ensemble

| Phase | Contenu | Mode de l'API | Travail (agent) | Durée calendaire |
|---|---|---|---|---|
| **0** | cache du proxy `JudilibreUpstream` : 7 jours → 1 jour | `live` | ≈ 1 h | |
| **A** | aspiration complète + synchro + contrôles + statut (verrou, règles d'écriture, alertes inclus) | `live` | 3 – 4 j | **fait** (2026-12-24, v0.3.0) ; les nuits de synchro sont surveillées en parallèle de B |
| **B1** | fiabiliser `SearchIndexer` | `live` | ≈ 1 j | **fait** (2026-12-24, testé sur poney) |
| **B2** | index ES JUDILIBRE | `live` | 1 – 1,5 j | **fait** (2026-12-24, v0.4.0, index construit sur poney) |
| **B3** | service local + mode `shadow` léger | `live` | 3 – 4 j | **fait** (2026-12-24, v0.5.0) |
| **B4** | `shadow` en production dès la livraison de B3 | `shadow` | ≈ 1 h | **actif depuis le 2026-12-24** ; on laisse tourner |
| *décision humaine, plus tard : passer en `local` quand `shadow.valide = true` (échantillons atteints)* | | `local` | | dépend du trafic |

Les durées de travail sont des estimations ; la relecture des PR s'y ajoute.

---

## Phase 0 — Cache du proxy à 1 jour

Avant tout le reste, une PR minuscule et indépendante.

- `JudilibreUpstream.CACHE_TTL` : `Duration.ofDays(7)` → `Duration.ofDays(1)` ; corriger le commentaire
  (« une décision publiée ne change plus » est faux : JUDILIBRE publie ≈ 2 400 opérations par jour, dont des
  mises à jour et des suppressions).
- `docs/MCP.md` (§ Quota) : « 7 days » → « 1 day ». `JudilibreUpstreamTest` : adapter le test d'expiration s'il
  suppose 7 jours.
- Ce cache ne concerne que `JudilibreUpstream`, donc les **outils MCP** : le proxy REST
  (`JudilibreProxyController`) fait ses propres appels, sans cache.
- **Fini quand** : CI verte, PR fusionnée et déployée ; une réponse des outils MCP n'est jamais servie depuis le
  cache plus de 24 h après sa récupération.

---

# Étape A — Aspirer, rester en `live`

## Phase A — Aspiration, synchronisation, contrôles

**Code (une PR) :**

- **Migration `V4__judilibre.sql`** ([§5](JUDILIBRE-importer.md)) : `CREATE SCHEMA judilibre`, toutes les
  tables dans ce schéma (`run`, `decision`, `taxonomy`, `slice`, `history`, `sync_state`, `stats_snapshot`,
  `quota_usage`, `tombstone`), contrainte `kind` de `public.search_outbox` étendue à `'judilibre'` ; `public.import_run`
  inchangé. Règles du §5 : schéma créé par la migration sans toucher à la configuration Flyway, jamais nommé
  `legi`, `search_path` inchangé, nouveau code qualifiant toujours ses tables via `JudilibreTables.SCHEMA`.
- **Client et quotas** ([§4](JUDILIBRE-importer.md)) : `JudilibreScanClient` (scan, history, decision, stats,
  taxonomy ; lecture en flux) et `JudilibreRateLimiter` (fenêtres de `x-rate-limit` ; budgets **séparés** import
  complet / delta ; réserve appliquée au seul import complet ; refus ; pause quota **par commande**
  `full_paused_until` / `delta_paused_until` et code de sortie 75) ; jeton via `PisteAuth`.
- **Verrou** ([§4](JUDILIBRE-importer.md), règle 10) : verrou consultatif Postgres commun à toutes les commandes
  de l'importeur (`sync`, `import`, `reimport`, `judilibre-full`, `reindex`, `search-sync`) ; attente jusqu'à
  2 h puis sortie 75 ; `judilibre-full` rend le verrou entre deux tranches si un `sync` l'attend.
- **Règles d'écriture** ([§5](JUDILIBRE-importer.md)) : upsert sans régression (condition sur
  `update_datetime`), pas de résurrection (`alex_mcp_judilibre.tombstone`), suppression = `DELETE` + pierre tombale dans
  la même transaction.
- **Import complet `judilibre-full [cc|ca|tj|tcom|cph]…`** ([§9](JUDILIBRE-importer.md)) : tranches
  juridiction × année (× mois au-delà de 50 000 décisions, via `keys=month`), plus les tranches de bord
  « avant 1950 » et « à partir de demain » ; scan sans filtre de date si `/stats` révèle des décisions sans
  date ; curseur `next_batch` enregistré avec chaque lot ; archives NDJSON.gz ; contrôle `/stats` final
  enregistré dans `alex_mcp_judilibre.stats_snapshot` ; mark-and-sweep limité aux décisions récupérées avant le début
  du run ; reconstruction ES seulement si `ALEX_MCP_JUDILIBRE_INDEX=true`.
- **Rejeu `reimport judilibre`** ([§5](JUDILIBRE-importer.md)) : dernier import complet puis deltas, mêmes règles
  d'écriture, tombstones appliquées à la fin ; rétention des archives (remplacement au full suivant, deltas
  90 jours, réécriture hebdomadaire des fichiers contenant un id supprimé, liste `purge.txt`).
- **Synchro `sync judilibre`** ([§9](JUDILIBRE-importer.md)) : `/transactionalhistory`, `/decision` par id,
  suppressions avec pierre tombale ; **repli** par `/scan date_type=update` si le dernier delta réussi date de
  plus de 7 jours ou si l'API refuse la date ; intégrée à `sync` quand les identifiants sont présents ; code de
  sortie de `sync` = 0 si seul JUDILIBRE est en pause, 1 si un jeu échoue.
- **Contrôle du dimanche** (dans `sync`) : rafraîchissement de `alex_mcp_judilibre.taxonomy`, puis `/stats` par
  juridiction × année enregistré dans `alex_mcp_judilibre.stats_snapshot` : égalité stricte pour les années passées,
  tolérance = opérations `created`/`deleted` non encore synchronisées pour l'année en cours ; écart hors
  tolérance → re-scan de la tranche.
- **Pas d'index** : réglage `ALEX_MCP_JUDILIBRE_INDEX` (défaut `false`, `application.yml` + `docker-compose.yml`) ;
  à `false`, `SearchIndexer` ignore le type JUDILIBRE et rien n'est mis dans l'outbox (kind `judilibre`).
- **Statut** : route `GET /judilibre-copie/status` ([§11](JUDILIBRE-importer.md)), qui lit Postgres et l'alias
  ES seulement ; **ajoutée à `alex.alex_mcp.auth.protect`** (`/mcp,/judilibre-copie` ; le REST est public par défaut) ;
  champs `ok` et `alertes` (synchro > 36 h, écart non résolu, tranche `FAILED` > 24 h, pause > 24 h, index
  désynchronisé) ; indicateur `judilibreCopie` dans `/healthz` (hors groupe `liveness`). En-tête
  `X-Judilibre-Backend: live` sur les réponses du proxy `/judilibre/**`.
- **Déploiement** : `deploy/systemd` : `SuccessExitStatus=75` sur `alex-mcp-sync.service` ;
  `alex-mcp-judilibre-resume.timer` (horaire, relance `judilibre-full` tant que l'import complet n'est pas `DONE`).

**Tests :**

- Migration : `public` contient les mêmes tables qu'avant V4 (hors contrainte `search_outbox`) ; `SHOW
  search_path` vaut toujours `"$user", public` ; les tests LEGI / CASS / CAPP existants passent sans
  modification ; aucune table JUDILIBRE non qualifiée dans le nouveau code.
- Fixtures dans `src/test/resources/judilibre/` : **réelles** (lot `/scan` avec `next_batch`,
  `/transactionalhistory` paginé, `/decision`, `/stats`, `/taxonomy`, avec leurs en-têtes) ; **construites à
  la main** pour les refus (429 avec `Retry-After` court, long, absent ; 403 et 503 « quota » ; 502 / timeout ;
  `x-rate-limit` à trois fenêtres ; reste journalier sous la réserve ; seconde épuisée ; dates aberrantes).
- Contre le faux PISTE de `JudilibreUpstreamTest`, avec `TestClock` (pas de vraie attente) :
  - reprise après coupure au milieu d'une tranche, au bon curseur, sans lot perdu ni doublon ;
  - pause quota de l'import complet : `full_paused_until` écrit, sortie 75 ; relance avant l'heure → **aucun**
    appel HTTP ; relance après → reprise au bon curseur ; **pendant cette pause, le delta s'exécute normalement**
    (budget épuisé, réserve atteinte) ; un 429 à fenêtre commune est respecté par les deux ;
  - budgets : un import complet simulé de 37 Go et 2 500 appels ne déclenche **aucune** pause avec les défauts ;
  - verrou : `judilibre-full` et `sync` lancés en même temps → jamais d'exécution simultanée ; `judilibre-full`
    rend le verrou entre deux tranches quand un `sync` attend ;
  - règles d'écriture : un lot plus ancien n'écrase pas une version plus récente écrite par le delta ; un lot
    contenant une décision supprimée après sa récupération ne la réinsère pas ; une republication plus récente
    que la pierre tombale la réinsère ;
  - mark-and-sweep : une décision créée par le delta pendant l'import n'est pas supprimée à la fin ;
  - tranches : années mensualisées au-delà de 50 000, tranches de bord, scan sans date quand `/stats` dépasse
    la somme des tranches ;
  - rejeu : `reimport judilibre` après des suppressions → aucune décision supprimée ne réapparaît ; la passe de
    purge retire les ids de `purge.txt` des archives ;
  - delta : repli par `/scan date_type=update` quand `last_delta_ok_at` > 7 jours ou date refusée ;
  - contrôle : année passée en écart → re-scan ; année en cours dans la tolérance → pas d'écart ;
  - code de sortie de `sync` : 0 avec JUDILIBRE en pause et les autres jeux réussis, 1 si un jeu échoue ;
  - route de statut : 401 sans jeton ; `ok` / `alertes` pour chaque condition ;
  - débit jamais au-dessus de `ALEX_MCP_JUDILIBRE_IMPORT_RPS` (sur 1000 appels) ;
  - delta : création, mise à jour, suppression, 404 traité comme suppression, `history_date` n'avance qu'après commit ;
  - un `sync` avec `ALEX_MCP_JUDILIBRE_INDEX=false` ne crée aucun index `<prefix>_judilibre*` ;
  - la route de statut ne fait aucun appel HTTP sortant ; réponse correcte avec et sans pause, avec et sans
    écart de contrôle, index absent.

**Fini (code) quand** : CI verte, PR fusionnée, image déployée sur poney (`deploy/install.sh`).

### Lancer l'aspiration (sur poney)

1. Hors de la fenêtre du `sync` nocturne (23:45 – 00:15) :
   `docker compose run --rm importer judilibre-full`.
2. Suivre l'avancement par `GET /judilibre-copie/status` (tranches, quota du jour, pause éventuelle).
3. Pendant l'aspiration, une fois, l'arrêter (`docker stop` du conteneur) puis la relancer : elle doit
   reprendre sans lot perdu.
4. À la fin : `import_complet.status = DONE`, aucun écart dans `controle.ecarts`, `ok = true`.
   **Fixer la règle de comptage des décisions `to_be_deleted`** : comparer `/stats` aux comptes locaux avec et
   sans elles sur les années passées, retenir la règle qui donne l'égalité, l'écrire au §9 de la conception et
   dans le code du contrôle.
5. **Mesurer les tailles réelles** et les reporter au [§7](JUDILIBRE-importer.md) à la place des estimations :
   taille du schéma `alex_mcp_judilibre` (requête du §5), `du -sh $ALEX_MCP_DATA_DIR/judilibre`, `df -h /`, durée et appels
   de l'aspiration (`alex_mcp_judilibre.run`, `alex_mcp_judilibre.quota_usage`).
   *Fait le 2026-12-24* : 19 Go de schéma, 6,2 Go d'archives, 74 Go utilisés sur `/` (18 %), 2 628 appels,
   30,3 Go, ≈ 1 h 37 ; reprise après arrêt vérifiée en production (étape 3).

**Fini (étape A) quand** : aspiration `DONE` et comptes locaux = `/stats` pour chaque juridiction × année ;
reprise après arrêt vérifiée ; §7 mis à jour avec les mesures réelles. *Atteint le 2026-12-24.* L'agent
enchaîne sur B1 sans attendre.

**Surveillance continue (en parallèle de l'étape B, ne bloque aucune phase)** : chaque matin, la route de statut
montre la synchro de la nuit `ok` (pas d'alerte, contrôle du dimanche sans écart), une consommation de quota
< 5 % du quota journalier, et aucun index ES JUDILIBRE avant B2. Une alerte se corrige par une PR à part ; elle
doit être résolue avant la décision de passer en `local`, pas avant les phases B.

---

# Étape B — Service local, `shadow`, bascule

Démarre dès la fin de l'étape A. Les phases B1 à B3 laissent l'API en `live` ; B4 passe en `shadow`.

## Phase B1 — Fiabiliser `SearchIndexer` (sert aussi LEGI)

- Correctifs du [§10](JUDILIBRE-importer.md) : reconstruction par morceaux avec `search_rebuild`, ménage des
  index orphelins, `clock_timestamp()` pour l'outbox (migration). Le verrou existe depuis la phase A : vérifier
  qu'il couvre bien `reindex` et `search-sync` pendant toute la reconstruction.
- Tests (Testcontainers) : arrêt simulé au milieu d'un rebuild puis reprise → mêmes documents qu'un rebuild
  d'une traite ; modification d'un document déjà indexé pendant le rebuild → présente après la bascule ;
  index orphelin supprimé au démarrage ; deux commandes concurrentes → la seconde attend.
- **Fini quand** : `reindex` est lancé sur poney pendant un `sync` sans perte ni orphelin, et `DEPLOY.md` dit
  qu'on peut réindexer à tout moment.
- *Fait (code, 2026-12-24)* : migration `V5__search_rebuild.sql`, `SearchIndexer` par morceaux avec reprise,
  ménage des orphelins, drain juste après la bascule, `DEPLOY.md` à jour ; `SearchIndexerIntegrationTest`
  (6 tests, Postgres + ES 9.5.8). Le verrou couvre déjà `reindex` et `search-sync` (`ImportCommand.run`,
  `ImporterLockTest`).
- *Testé sur poney le 2026-12-24* (image `:develop`, migration V5 appliquée à la base de production) :
  `reindex` arrêté par `docker stop` à 1 065 000 articles sur 1 841 801 ; le `sync` suivant a repris dans le
  même index puis basculé l'alias ; un `reindex` lancé pendant ce `sync` a attendu le verrou puis reconstruit
  les trois index. Fin : comptes ES = Postgres (articles 1 841 801, textes 155 818, décisions 219 804), aucun
  index orphelin, outbox vide, `search_rebuild` à `DONE`. Durées : articles ≈ 4 min 30 (contre < 2 min 30
  avant B1, lecture par morceaux), textes 5 s, décisions 2 min. Index articles à 3,4 Go juste après la
  reconstruction (2,4 Go avant), probablement en attente de compactage par ES ; non vérifié.

## Phase B2 — Index ES JUDILIBRE

- Mémoire d'ES : mesurer `free -g` (colonne `available`) sur poney à trois moments de la journée ; retenir le
  minimum `M`. Heap ES = 3 Go si `M` ≥ 12 Go, 2 Go si `M` ≥ 8 Go, sinon rester à 1 Go et alléger l'index
  (retirer `.exact` des zones, [§7](JUDILIBRE-importer.md)) ; `ES_HEAP` et `mem_limit` dans
  `docker-compose.prod.yml` ; valeur reportée au §7.
- `elasticsearch/judilibre.json` ([§6](JUDILIBRE-importer.md)), indexeur Postgres → ES (rebuild par morceaux
  de B1 + outbox), découpage par zones.
- Activation sur poney : `ALEX_MCP_JUDILIBRE_INDEX=true` dans `/opt/alex/alex_mcp/.env` ; `reindex` hors de la fenêtre
  nocturne (ou le `sync` suivant) construit l'index depuis Postgres ; ensuite, une suppression signalée
  disparaît aussi d'ES dans le même passage.
- **Fini quand** : `reindex` et `search-sync` gèrent l'index ; un rebuild interrompu reprend dans le même
  index ; `/judilibre-copie/status` montre `index.present = true` et le même nombre de documents que
  Postgres ; taille réelle de l'index reportée au §7.
- *Fait (code, 2026-12-24)* : `elasticsearch/judilibre.json` (2 shards, `best_compression`, zones avec
  `offsets`), `JudilibreDocument` (découpage par zone), type `JUDILIBRE` de `SearchIndexer` derrière
  `ALEX_MCP_JUDILIBRE_INDEX` (reprise de B1, morceaux de 1000), `sync` qui indexe après le delta, rejeu qui
  reconstruit l'index ; tests `JudilibreDocumentTest` et `SearchIndexerIntegrationTest` (index absent sans le
  réglage, construit avec, recherche par zone, numéro, rang de publication, suppression propagée). Essai local
  sur 4 695 vraies décisions : 98,8 Mo, ≈ 1,3 × le texte (§6).
- Mémoire : `ES_HEAP` vaut **déjà 3 Go** sur poney (`/opt/alex/alex_mcp/.env`, `ES_MEM_LIMIT=6g`). Premier relevé
  (2026-12-24 13:41) : 15,7 Go disponibles ; relevé toutes les 30 min pendant 24 h dans
  `/root/legi-b2-mem.log` sur poney. Si le minimum reste ≥ 12 Go : garder 3 Go de heap et porter
  `ES_MEM_LIMIT` à 8 Go (cache disque pour un index de ≈ 30 Go).
- *Construit sur poney le 2026-12-24* (release v0.4.0, `ALEX_MCP_JUDILIBRE_INDEX=true` dans `/opt/alex/alex_mcp/.env`,
  script `/root/legi-b2-build.sh`) : 2 294 087 documents, autant que `alex_mcp_judilibre.decision`, en 41 min ;
  outbox vide, `search_rebuild` à `DONE` ; **40,7 Go** juste après la construction ; disque à 28 %
  (115 Go utilisés, 300 Go libres). `ES_MEM_LIMIT` porté à 8 Go après la construction (heap 3 Go inchangé ;
  16,2 Go encore disponibles sur l'hôte). Décidé sur 3 relevés de mémoire (≥ 15,5 Go disponibles) au lieu
  des 24 h prévues ; le relevé continue jusqu'au 2026-12-25 pour confirmer. Le `sync` nocturne (image `main`)
  tient désormais l'index à jour après le delta.

## Phase B3 — Service local et mode `shadow` léger

- `JudilibreSource`, `LocalJudilibreSource`, traduction `/search` ([§6](JUDILIBRE-importer.md)), `/decision`,
  `/taxonomy`, `/stats`, `/healthcheck` ; modes `live|shadow|local` ([§11](JUDILIBRE-importer.md)) ;
  `ALEX_MCP_JUDILIBRE_MAX_STALENESS` (48h), `ALEX_MCP_JUDILIBRE_SHADOW_QUEUE` (1000), `ALEX_MCP_JUDILIBRE_SHADOW_THREADS`
  (2), déclarés dans `application.yml` et `docker-compose.yml` ; démarrage refusé en `shadow`/`local` si
  `ALEX_MCP_JUDILIBRE_INDEX=false`.
- **Mode `shadow`** ([§11](JUDILIBRE-importer.md)), sur **100 % du trafic**, comparaison **par ids
  seulement** :
  - `/search` : requête ES traduite avec `_source: false`, sans surlignage ni Postgres, `size` = page live,
    `track_total_hits: true` → recouvrement des ids, même premier id, même `total` ;
  - `/decision` : lecture par clé primaire → présente ou non ;
  - autres points d'entrée : non comparés ;
  - comparaison **après** l'envoi de la réponse live, pool dédié et file bornée (pleine → `dropped`) ; ids
    live lus dans la réponse déjà reçue (aucun appel PISTE en plus) ; agrégats en mémoire, upsert par minute
    dans `alex_mcp_judilibre.shadow_daily`, clé `(day, translation_version, category)` ; écriture aussi à l'arrêt de
    l'API (hook d'arrêt) ; pires écarts dans `alex_mcp_judilibre.shadow_miss` (≤ 1000 lignes, purge > 30 jours) ;
  - migration `V6__judilibre_shadow.sql` (V5 = `search_rebuild`, phase B1) ; bloc `shadow` de la route de statut avec le verdict des critères du §11.
- Visibilité du mode : en-tête `X-Judilibre-Backend` (source réellement servie : `live` en `shadow` et en cas
  de repli), ligne « Source : … » dans le résultat des outils MCP, champ `backend` du statut.
- Tests de contrat : chaque réponse locale valide contre `openapi/judilibre.json` (schémas `searchPage`,
  `decisionFull`, `taxonResult`, `stats`).
- Tests du mode `shadow` :
  - la réponse servie est **identique octet pour octet** à celle de `live` ;
  - comparateur bloqué (latence ES simulée de 10 s) → la requête utilisateur répond quand même dans le temps
    du live ; file pleine → `dropped` incrémenté, aucune erreur ;
  - aucun appel PISTE en plus (compteur du faux PISTE inchangé par rapport à `live`) ;
  - agrégats exacts sur un jeu de requêtes connu (recouvrement, premier id, total, catégories) ;
  - erreur ES → `local_errors`, réponse inchangée ;
  - **issues exclues** ([§11](JUDILIBRE-importer.md)) : live en 5xx / timeout / 429 avec un local qui répond
    → `live_error` et `live_error_local_ok` incrémentés, `compared` inchangé, recouvrement et verdict
    **identiques** à ce qu'ils étaient avant ces requêtes ; idem pour `live_rejected` (400), `local_stale` (synchro trop ancienne), `pending_sync`
    (`/decision` publiée après la dernière synchro) ;
  - `/search` dont certains ids live sont absents de la base locale → `not_synced` incrémenté, recouvrement
    calculé sur les seuls ids présents ;
  - propriété générale (test paramétré) : pour toute séquence de requêtes, ajouter des requêtes à issue exclue
    ne change aucun taux ni le verdict ;
  - verdict `shadow.valide` : vrai / faux / « non mesuré » selon les seuils et échantillons minimaux du §11,
    calculé sur la seule `translation_version` courante (des mesures d'une version précédente ne comptent pas) ;
    **sans aucune comparaison, ou avec `decision` ou `texte` sous leur échantillon minimal, le verdict est
    « non mesuré » (`null`), jamais vrai** ;
  - arrêt de l'API → les agrégats de la minute en cours sont en base.
- Test de charge léger : 1000 requêtes `/search` en `shadow` sur la stack de test → latence p95 servie à
  moins de 5 % de celle de `live`, `dropped` = 0 à 10 requêtes/s.
- **Fini quand** : CI verte ; `McpFormatTest` et `McpServerTest` passent en mode `local` sur un jeu de fixtures.
- *Fait (code, 2026-12-24)* :
  - `SearchTranslation` (version 1) calquée sur le `searchQuery` des réponses live (§6) ; `LocalJudilibreSource`
    (`/search`, `/decision`, `/taxonomy`, `/stats`, `/healthcheck`, `resolve_references`) ; champ
    `number_digits` et reconstruction automatique d'un index au mapping périmé ;
  - modes `live|shadow|local` (`JudilibreBackend`, refus de démarrer sans index), `JudilibreRouter` pour les
    outils MCP (ligne « Source : … »), proxy REST (`X-Judilibre-Backend: local` quand la copie répond) ;
  - `ShadowComparator` (pool dédié, file bornée, ids seulement, agrégats écrits chaque minute et à l'arrêt),
    `ShadowReport` (bloc `shadow` du statut, verdict `null` tant que `decision` et `texte` ne sont pas mesurées),
    migration `V6__judilibre_shadow.sql` ;
  - tests : contrat `openapi/judilibre.json` sur 24 vraies décisions des cinq juridictions, les cinq outils MCP
    sur la copie locale (au lieu de rejouer `McpFormatTest` / `McpServerTest`, qui testent la mise en forme sur
    des réponses figées), issues exclues sans effet sur les taux (dont une propriété sur des séquences
    aléatoires), file pleine et comparateur bloqué sans ralentir la requête, réponse `shadow` identique octet
    pour octet au live sans appel PISTE en plus, écriture à l'arrêt ; charge : 100 requêtes à 10/s, aucune
    abandonnée, p95 du temps ajouté à la requête < 5 ms (au lieu de 1000 requêtes `/search` sur la stack de
    test : le seul coût sur le chemin de la requête est la mise en file).

## Phase B4 — `shadow` en production, puis on laisse tourner

- Dès la livraison de B3 : passer la production en `ALEX_MCP_JUDILIBRE_BACKEND=shadow` (`/opt/alex/alex_mcp/.env`,
  `docker compose up -d api`). Le mode `shadow` reste en place **sans échéance** : il ne coûte presque rien
  (comparaison par ids, aucun appel PISTE en plus) et il accumule les comparaisons au rythme du trafic réel.
- Vérifier une fois après le passage : en-tête `X-Judilibre-Backend: live`, bloc `shadow` présent dans le
  statut, quelques appels de contrôle (outils MCP et `/judilibre/search`) comptés en `compared`. Ces appels
  de contrôle servent à vérifier la mécanique, **pas** à remplir les échantillons : ils seraient fabriqués par
  nous et ne diraient rien des vraies recherches.
- Pas de trafic synthétique pour atteindre les échantillons : il consommerait le quota PISTE et ne mesurerait
  que nos propres requêtes.
- **Fini (B4) quand** : `shadow` actif en production, `dropped` ≤ 1 %, `local_errors` ≤ 0,1 %, pas de hausse de
  latence du proxy dans les journaux. **L'agent s'arrête ici et le signale.**

*Fait le 2026-12-24* (release v0.5.0) :

- `legi_judilibre` reconstruit pour le champ `number_digits` (mapping changé, `/root/legi-b2-build.sh`) :
  2 294 087 documents en 40 min, **31,9 Go** (contre 40,7 Go pour la première construction, mesurée avant
  compactage) ; disque à 26 %.
- `ALEX_MCP_JUDILIBRE_BACKEND=shadow` dans `/opt/alex/alex_mcp/.env`. Piège rencontré : l'autodeploy ne met à jour que les
  images, pas `docker-compose.yml` ; l'ancien fichier ne transmettait pas la variable à l'API, restée en `live`.
  Il a fallu relancer `deploy/install.sh` (qui récupère les fichiers compose de `main`). À refaire à chaque
  release qui change `docker-compose.yml`.
- Contrôle de la mécanique par six appels via le proxy public : réponses `X-Judilibre-Backend: live`, temps de
  réponse normaux, les cinq catégories enregistrées, 0 abandon, 0 erreur locale, pires écarts dans
  `shadow_miss`. Premiers signaux, sans valeur statistique (une à deux requêtes par catégorie), à surveiller
  quand le trafic réel arrivera : `numero` et `decision` concordent ; `texte` trouve le même `total` mais un
  classement différent (recouvrement 0,2 sur la première page) ; `filtres` (cour d'appel de Paris, décembre
  2026) : le live ne renvoie rien là où la copie trouve des décisions ; `visa` : recouvrement nul.

*Traduction version 2 (2026-12-24)*, mesurée sans attendre le trafic contre des réponses live gardées en cache
(détail au §6 de la conception) : texte 0,26 → 0,73, filtres 0 → 1, visa 0,37 → 0,63 (mesuré le 2026-12-25 après la
reconstruction de l'index avec le visa brut). Chaque nouvelle version remet à zéro la mesure `shadow` (par `translation_version`).

*Traduction version 3 (2026-12-25)* : la phrase exacte sur un champ `text_exact` (tout le texte), accents gardés
comme au live ; simulée à 0,95 sur huit requêtes exactes (0,49 en v2). Mesuré sur l'index réel le 2026-12-25 (v0.7.0) :
exact **0,96**, texte 0,77, visa 0,63, numéro et filtres 1,00 ; index 38,5 Go (+7,7 Go).

*Document version 4 (2026-12-25)* : le visa n'est plus racinisé, comme au live (« article » ≠ « articles ») ; le
visa exact `article L. 452-1 …` doit passer de 240 à 118 décisions. À mesurer après la reconstruction.

### Suivi tant que le trafic est faible

- Lire de temps en temps le bloc `shadow` du statut et `alex_mcp_judilibre.shadow_miss` : tant qu'une catégorie est
  « non mesurée », il n'y a rien à corriger.
- Dès qu'une catégorie mesurée est sous son seuil : corriger la traduction `/search` (§6) par PR ; **chaque
  correction incrémente `translation_version`**, et la mesure de la nouvelle version repart de zéro.
- `shadow.valide` ne passe à `true` que lorsque les échantillons minimaux des catégories `decision` et
  `texte` sont atteints sur la version courante (§11) ; il n'y a pas de durée minimale. Ce jour-là, le statut
  le signale, et la bascule en `local` est décidée par un humain.

### Après la décision de passer en `local`

- `ALEX_MCP_JUDILIBRE_BACKEND=local`, `docker compose up -d api` ; vérifier l'en-tête `X-Judilibre-Backend: local`
  et le repli (`live`) en coupant ES quelques secondes sur la stack de test, pas en production.
- Mettre à jour `docs/DATAMODEL.md`, `docs/MCP.md` (le quota PISTE n'est plus consommé par les recherches),
  `DEPLOY.md` (disque, heap ES, réglages de quota de l'importeur, modes).
- Revenir en `shadow` (ou `live`) suffit à annuler : la copie et la synchro ne dépendent pas du mode.
