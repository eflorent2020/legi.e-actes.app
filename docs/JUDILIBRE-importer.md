# JUDILIBRE : copie locale exhaustive (conception)

> Conception : API, quotas, modèle de données, index, volumes, reprise. Les étapes de réalisation, à
> exécuter par un agent phase par phase, sont dans [JUDILIBRE-importer-plan.md](JUDILIBRE-importer-plan.md).
> Mesures réelles prises le 2026-12-23 sur l'API de production (PISTE, application du projet), et sur
> poney.pianoml.org (disque, tailles Postgres / Elasticsearch, débit de l'API depuis le serveur).
> Mesures de l'import complet réel (phase A, nuit du 2026-12-23 au 24, sur poney) reportées aux §4, §5, §7,
> §8 et §10 : 2 294 087 décisions, 2 628 appels, 30,3 Go téléchargés, ≈ 1 h 37, schéma `judilibre` 19 Go.

## 1. Objectif

Aujourd'hui `/judilibre/**` et les outils MCP `judilibre_*` / `jurisprudence_question` interrogent l'API
JUDILIBRE en direct (`JudilibreProxyController`, `JudilibreUpstream` et son cache en mémoire). Cible :

1. **Aspirer** toute la base JUDILIBRE dans Postgres (source de vérité locale), puis la tenir à jour chaque nuit,
   suppressions comprises.
2. **Indexer** dans Elasticsearch pour **servir le contrat actuel** (`openapi/judilibre.json` v1.2.5) **sans
   appeler JUDILIBRE** : `/search`, `/decision`, `/taxonomy`, `/stats`, `/healthcheck` (et, en option,
   `/export`, `/scan`).
3. Garder le mode « live » comme repli, avec un mode « shadow » pour mesurer l'écart avant bascule.

Démarche directe (cf. le plan) : **étape A**, on code l'aspiration, on la lance, et l'API reste en proxy
(`live`) — la copie Postgres est complète, synchronisée chaque nuit et contrôlée chaque semaine. **Étape B**,
enchaînée sans attendre : index ES, service local et mode `shadow` sur **100 % du trafic** (comparaison
légère, par ids), mis en production dès qu'ils sont livrés. On passe en `local` plus tard, quand le trafic réel
a fourni assez de comparaisons pour valider l'écart (§11) : le site n'a pas encore d'utilisateurs, donc aucune
durée fixe d'observation n'est prévue.

Même architecture que LEGI (cf. `docs/DATAMODEL.md`) : source → Postgres → Elasticsearch, jamais source → ES.

## 2. Ce que l'API permet (mesuré)

| Point d'entrée | Usage dans l'import | Constat |
|---|---|---|
| `GET /scan` | import complet | curseur : chaque réponse donne `next_batch` (query string complète, avec `searchAfter=…`) ; **pas de plafond** de 10 000. `batch_size` ≤ 1000. 1000 décisions ≈ **10 Mo, ≈ 1,1 s depuis poney** (8,6 Mo/s ; 3 requêtes parallèles : ≈ 12 Mo/s cumulés, le goulot est côté JUDILIBRE) |
| `GET /export` | **ne pas utiliser** | pagination `batch` numérotée, plafonnée comme `/search` |
| `GET /transactionalhistory` | synchro incrémentale | `created` / `updated` / `deleted` après `date`, 500 par page, `next_page` **valable 1 minute**. Mesuré : 124 889 opérations du 2026-11-01 au 2026-12-23 ≈ **2 400 / jour** |
| `GET /decision?id=` | rafraîchir une décision | même forme `decisionFull` que `/scan` |
| `GET /stats` | contrôle d'exhaustivité | **une juridiction à la fois** (sans filtre, ne renvoie que `cc`) ; `keys` parmi `jurisdiction, source, location, year, month, chamber, formation, solution, type, nac, themes, publication, filetype` |
| `GET /taxonomy` | listes de libellés | ids : `cc, ca, tj, tcom, cph, all, chamber, date_type, field, filetype, formation, jurisdiction, location, operator, order, publication, solution, sort, source, theme, type` (+ `context_value` = juridiction) |

**Pièges constatés (à respecter dans le client) :**

- Toujours passer `order=asc` **et** `date_type=creation` explicitement : sans eux, `/scan` a renvoyé un tri
  décroissant et a filtré sur la date de mise à jour, contrairement à la doc.
- `date_type=creation` filtre en pratique sur **`decision_date`** (vérifié : tcom mars 2025 → décisions du
  2025-03-31). `date_type=update` filtre sur `update_date`.
- Le curseur s'appelle `searchAfter` dans `next_batch` mais `search_after` dans la spec : **réutiliser
  `next_batch` tel quel**, ne jamais reconstruire la query string. Il ne contient que des valeurs de tri
  (`0&<date ms>&<id>`), sans session serveur : il **reste valable après un arrêt de plusieurs heures**, ce qui
  en fait un point de reprise.
- Pas de compression HTTP (pas de `Content-Encoding: gzip` même demandé) : prévoir la bande passante brute.
- Dates aberrantes en base (`ca` : `min_decision_date` = `0201-02-24` ; `cc` remonte à 1860) : parser sans
  échouer, prévoir une tranche « avant 1950 ».
- `update_date` bouge beaucoup (ré-pseudonymisations, enrichissements) : une décision ancienne peut être mise à jour.
- `to_be_deleted` existe dans `decisionFull` : exclure de la recherche.
- Des textes contiennent le caractère NUL (`\u0000`, vu dans une décision de la Cour de cassation de 2025),
  que Postgres refuse dans `text` et `jsonb` : le retirer de tous les champs avant écriture (constaté pendant
  l'import réel : la tranche échouait).
- `cc` : `source` = `dila` (404 849, l'historique déjà présent dans notre jeu CASS) + `jurinet` (167 587).

## 3. Volumes (mesurés le 2026-12-23)

| Juridiction | Décisions | Depuis | Rythme récent | JSON moyen / décision (échantillon) |
|---|---:|---|---|---:|
| `cc` Cour de cassation | 572 436 | 1860 | ~16 000 / an | 21,5 Ko |
| `ca` Cours d'appel | 666 635 | 2022 (massif) | ~130 000 / an | 13,4 Ko |
| `tj` Tribunaux judiciaires | 821 645 | 2023-12 | ~327 000 / an | 16,6 Ko |
| `tcom` Tribunaux de commerce | 231 123 | 2025 | ~115 000 / an | 10,0 Ko |
| `cph` Prud'hommes | 2 248 | 2026-10 | en montée (probablement > 100 000 / an) | ? |
| **Total** | **≈ 2,29 M** | | **≈ +600 000 / an** et en hausse | **≈ 16 Ko** |

- JSON brut total ≈ **37 Go** (dont le texte intégral ≈ 31 Go). Compressé (gzip/zlib) : ratio mesuré 0,20–0,22 → **≈ 8 Go**. *Mesuré à l'import (2026-12-24) : 30,3 Go de JSON téléchargés, 6,2 Go en NDJSON.gz.*
- Pièces jointes (`files` : rapports, avis…) : quelques milliers de décisions seulement (`/stats?keys=filetype`) ;
  on garde les **liens**, on ne télécharge pas les PDF (v1).

## 4. Quota PISTE et stratégie de débit

### Ce qu'on sait, et ce qu'on ne sait pas

**Ce qui est documenté** (CGU open data PISTE, notes de clients tiers) : PISTE peut appliquer des quotas
**par seconde, par minute ou par jour**, portant sur le **nombre d'appels ou sur le volume téléchargé**, et
s'appliquant à **toute l'application ou à une seule méthode** de l'API. Les valeurs réelles **ne sont publiées
nulle part** : elles se lisent dans la console PISTE (« API sélectionnées » → « Actions » → « Consulter les
quotas »). Les CGU permettent aussi de suspendre un accès en cas d'usage abusif : on ne « teste » pas les limites
en production.

**Ce qu'on a observé** (2026-12-23, depuis poney et depuis un poste de dev). L'en-tête est le même pour les 8
méthodes (`healthcheck`, `taxonomy`, `stats`, `search`, `decision`, `export`, `scan`, `transactionalhistory`) :

```
x-rate-limit: [{"window":4356,"type":"throttle","remaining":999967},{"window":0,"type":"throttle","remaining":19}]
```

- Deux fenêtres : **≈ 1 000 000 appels / jour** (`window` = secondes jusqu'à 00:00 UTC) et **20 appels / s**.
- Les deux compteurs baissent d'une unité quel que soit le point d'entrée : le quota observé porte sur
  **toute l'application**, et il est **partagé avec le proxy live et les outils MCP en production**.
- `/scan` (10 Mo par réponse) ne décompte pas plus qu'un `/healthcheck` : rien n'indique de quota en volume,
  mais **l'absence dans l'en-tête ne prouve pas son absence** côté passerelle.

**Quotas retenus pour le plan** (d'après l'en-tête observé ; on ne consulte pas la console PISTE et on ne
provoque aucun refus pour en voir la forme) :

| Quota | Valeur retenue | Source |
|---|---|---|
| Appels par jour, toute l'application | 1 000 000, remise à zéro à 00:00 UTC | fenêtre longue de `x-rate-limit` |
| Appels par seconde, toute l'application | 20 | fenêtre `window: 0` de `x-rate-limit` |
| Volume, par minute, par méthode | aucun observé ; **non supposé**, mais un refus imprévu est géré comme une pause quota | absence dans l'en-tête |
| Partage | **une seule application PISTE**, commune à l'import, au proxy live et aux outils MCP | compteurs décrémentés par toutes les méthodes |

**Risque connu, hors de ce plan** : le proxy REST `/judilibre/**` est **public** (l'authentification,
`alex.alex_mcp.auth.protect`, ne protège que `/mcp` par défaut). N'importe qui peut donc consommer le quota PISTE
partagé à travers lui. La réserve protège l'importeur et les outils MCP d'un épuisement partiel, pas d'un abus
massif ; à traiter séparément (authentification ou limitation du proxy).

Forme d'un refus : non observée. Le client traite comme un refus de quota tout 429, et tout 403 / 503 dont le
corps mentionne un quota, avec ou sans `Retry-After` (règle 6 ci-dessous). Il ne code en dur aucune fenêtre :
il applique celles qu'annonce l'en-tête, quel que soit leur nombre, et s'impose en plus son propre budget.

Besoins :

| Opération | Appels | Durée estimée |
|---|---:|---|
| Import complet (`/scan`, 1000/lot) | ≈ 2 300 + ~150 tranches (**mesuré : 2 628 appels**, dont ≈ 2 430 `/scan`, le reste `/stats` et taxonomie ; 236 tranches) | estimé ≈ 50 min – 1 h 15 ; **mesuré : ≈ 1 h 37** à 2 en parallèle, 4 appels/s |
| Synchro quotidienne (historique + `/decision` par id) | ≈ 5 + 2 400 | ≈ 10 min à 4 appels/s |
| Contrôle hebdomadaire (`/stats` × juridiction × clé) | ≈ 20 | négligeable |

Durée totale d'un import complet sur poney :

| Étape | Durée |
|---|---|
| Téléchargement + écriture Postgres (en flux, ≈ 37 Go à 8,6–12 Mo/s) | 50 min – 1 h 15 ; **mesuré : 30,3 Go en ≈ 1 h 37, soit ≈ 5,2 Mo/s** (≈ 8 min, arrêt pour un correctif, puis 1 h 28 de reprise depuis les curseurs) |
| Contrôles `/stats`, taxonomie | quelques minutes ; **mesuré : contrôle de fin d'import en 26 s, aucun écart** |
| Construction de l'index ES depuis Postgres (étalon : `legi_articles`, 1,84 M docs / 2,4 Go en < 2 min 30, soit ≈ 1 Go/min ; JUDILIBRE ≈ 30 Go, textes longs, offsets) | 30 – 60 min |
| **Total** | **≈ 1 h 30 – 2 h 30**, 3 h si l'API ralentit ; **mesuré sans ES : ≈ 1 h 37** (débit réel ≈ moitié de l'échantillon du soir, la nuit, depuis poney) |

Concurrence utile : 2 (au-delà, le gain est faible car le goulot est côté JUDILIBRE).

Avec ces quotas, un import complet consomme ≈ 2 500 appels (mesuré : 2 628, soit 0,26 % du quota journalier ;
aucune pause, aucun refus ; `remaining` du jour encore à 994 654 en fin d'import) et le delta ≈ 2 400
par jour : **ni l'un ni l'autre ne devrait jamais toucher le quota**. La pause quota ci-dessous est un filet de
sécurité (quota non annoncé, trafic MCP exceptionnel, changement de politique PISTE), pas le régime normal.

### Règles d'implémentation (`JudilibreRateLimiter`, partagé par tout le processus importeur)

1. **Identifiants** : ceux du proxy (`ALEX_MCP_JUDILIBRE_CLIENT_ID/SECRET`, déjà dans `.env`). Le quota étant
   partagé avec les utilisateurs MCP, l'importeur se limite lui-même (règles 2, 3 et 5).
2. **Débit propre** : seau à jetons à **4 appels/s** (`ALEX_MCP_JUDILIBRE_IMPORT_RPS`, soit 20 % de la limite de
   20/s : il en reste 16 pour le proxy), concurrence **2** pour `/scan` (`ALEX_MCP_JUDILIBRE_IMPORT_CONCURRENCY`).
3. **Budgets journaliers propres, séparés** pour l'import complet et pour le delta, afin qu'une pause de l'un
   ne bloque jamais l'autre :
   - import complet : `ALEX_MCP_JUDILIBRE_DAILY_CALLS` = **50 000** (5 % du quota journalier, 20 fois le besoin d'un
     import complet) et `ALEX_MCP_JUDILIBRE_DAILY_BYTES` = **50 Go** (un import complet, 30,3 Go mesurés, tient dans une
     journée ; la borne protège la bande passante si un quota en volume existe sans être annoncé) ;
   - delta et contrôles : `ALEX_MCP_JUDILIBRE_DELTA_DAILY_CALLS` = **10 000** (≈ 4 fois le besoin quotidien), sans
     borne en volume (≈ 40 Mo par jour).
   Consommation comptée dans `alex_mcp_judilibre.quota_usage (day, scope, calls, bytes)`, jour UTC, `scope` = `full` ou `delta`.
4. **Lecture de `x-rate-limit` à chaque réponse**, pour **toutes** les fenêtres annoncées (pas seulement deux) :
   dernière valeur connue gardée en mémoire et dans `alex_mcp_judilibre.quota_usage`.
5. **Avant chaque appel**, pour chaque fenêtre connue :
   - fenêtre courte (`window` ≤ 120 s) et `remaining` ≤ 5 → attendre la fin de la fenêtre (+ 1 s), pour laisser
     de la marge au proxy dans la même seconde ;
   - fenêtre longue et `remaining` sous la **réserve** (`ALEX_MCP_JUDILIBRE_RESERVE` = **200 000**, soit 20 % du quota
     journalier gardés pour le proxy et les outils MCP) → **pause quota de l'import complet** (ci-dessous) ;
     le delta, lui, continue tant que la fenêtre n'est pas épuisée : ses ≈ 2 400 appels passent avant tout ;
   - budget propre de la commande (règle 3) épuisé → **pause quota de cette commande seulement**.
6. **Réponse de refus** :
   - 429 avec `Retry-After` ≤ 120 s → attendre puis rejouer **la même requête** ;
   - 429 avec `Retry-After` > 120 s, ou sans `Retry-After` après 3 essais espacés (5, 30, 120 s) → **pause quota** ;
   - 403 ou 503 dont le corps mentionne un quota (`quota`, `throttl`, `rate`) → traité comme 429 ;
   - 502 / 504 / timeout → backoff exponentiel avec jitter (1, 2, 4… 60 s), 8 essais, puis échec de la
     **tranche** (`FAILED`, reprise au prochain passage), pas de la commande.
7. **Jamais de boucle serrée** sur un refus : au pire 1 appel toutes les 2 minutes pendant les essais, pour ne pas
   être pris pour un usage abusif.
8. Jeton OAuth : `PisteAuth` (renouvellement avant expiration, et une seule fois sur 401).
9. Parsing en **streaming** (Jackson `JsonParser`) : une réponse de 1000 décisions fait 10–20 Mo.
10. **Une seule commande à la fois** : verrou consultatif Postgres (`pg_try_advisory_lock`) commun à toutes les
    commandes de l'importeur (`sync`, `import`, `reimport`, `judilibre-full`, `reindex`, `search-sync`), **dès la
    phase A**. `judilibre-full` (timer horaire) et `sync` (nocturne) ne se chevauchent donc jamais : la seconde
    commande attend le verrou (jusqu'à 2 h, puis sortie 75 et reprise au passage suivant). Le `sync` nocturne
    étant prioritaire, `judilibre-full` rend le verrou entre deux tranches si un `sync` l'attend.

### Pause quota et reprise

La pause quota est un **arrêt propre**, pas une erreur :

1. Le lot en cours est soit entièrement écrit (et son `next_batch` enregistré dans la même transaction), soit
   abandonné et rejoué à la reprise : jamais de lot à moitié appliqué.
2. Les tranches non terminées restent `RUNNING` avec leur curseur. La pause est enregistrée **par commande**
   dans `alex_mcp_judilibre.sync_state` : `full_paused_until` / `full_paused_reason` pour l'import complet,
   `delta_paused_until` / `delta_paused_reason` pour le delta et les contrôles. Valeur : fin de la fenêtre
   épuisée (`now + window`, ou `now + Retry-After`, ou minuit UTC pour un budget propre) ; raison : `daily_calls`,
   `daily_bytes`, `429`, `reserve`… Un refus de PISTE (429, quota) pause la commande qui l'a reçu ; si la fenêtre
   annoncée est commune (quota de l'application), l'autre commande la respecte aussi, mais **jamais** à cause du
   budget propre ou de la réserve de la première.
3. La commande se termine avec le code **75** (`EX_TEMPFAIL`) : `alex-mcp-sync.service` le déclare dans
   `SuccessExitStatus=75`, pour que systemd ne le compte pas comme un échec ; un journal `WARN` explicite
   indique la raison et l'heure de reprise. Les autres jeux (LEGI, CASS, CAPP) du même `sync` ne sont pas
   affectés. Code de sortie de `sync` : **0** si tous les jeux ont réussi ou si seul JUDILIBRE est en pause
   (avec le `WARN`), **1** si un jeu a échoué.
4. **Reprise** : chaque commande JUDILIBRE vérifie d'abord **sa** pause. Avant cette heure, elle sort tout de
   suite (code 75, sans appeler l'API). Après, elle repart des curseurs (tranches) ou de `history_date` (delta),
   cf. §10. Un timer `alex-mcp-judilibre-resume.timer` (toutes les heures) relance `judilibre-full` tant que
   l'import complet n'est pas terminé, pour ne pas attendre la nuit suivante ; le delta reste dans le `sync`
   nocturne.
5. **Import réparti sur plusieurs jours** : seulement si un budget propre ou un refus imprévu l'impose ; l'import reprend alors le lendemain là où il s'est arrêté ; l'ordre des tranches (cc d'abord, puis ca, tj, tcom, cph, du plus récent au plus
   ancien) fait que les décisions les plus utiles arrivent les premières.
6. **Le delta n'est jamais bloqué par l'import complet** : budget séparé (règle 3), pause séparée (point 2),
   réserve non applicable au delta (règle 5), priorité au verrou (règle 10) ; les suppressions sont appliquées
   en moins de 24 h même pendant un import long.
7. **Visibilité** : la route `GET /judilibre-copie/status` (§11) expose les pauses (import complet et delta,
   avec leur raison), la consommation du jour par commande, le dernier `x-rate-limit` et l'avancement par tranche, en lisant Postgres seulement
   (aucun appel à PISTE) ; `docs/DEPLOY.md` donne aussi la requête SQL équivalente
   (`SELECT jurisdiction, status, received, expected FROM alex_mcp_judilibre.slice`).

## 5. Modèle de données Postgres (migration `V4__judilibre.sql`, schéma `alex_mcp_judilibre`)

**Schéma séparé `alex_mcp_judilibre`** (nommé `judilibre` jusqu'à la v0.7 ; organisation des schémas :
docs/DATAMODEL.md) : toutes les tables JUDILIBRE y vivent (`alex_mcp_judilibre.decision` ne heurte pas
`alex_mcp_legi.decision` de CASS/CAPP). Règles :

1. Le schéma est créé par Flyway (`spring.flyway.schemas`, `Schemas.flyway`), comme `alex_mcp_legi` et
   `alex_mcp` ; l'historique Flyway est dans `alex_mcp`.
2. Il n'est **pas dans le `search_path`** (`alex_mcp_legi, alex_mcp`, posé par l'application) : la table
   `decision` existe dans les deux schémas.
3. Le code JUDILIBRE qualifie donc toujours ses tables (`alex_mcp_judilibre.decision`), via une constante
   unique (`JudilibreTables.SCHEMA` = `Schemas.JUDILIBRE`). `CopyBuffer` accepte un nom qualifié tel quel
   (`COPY alex_mcp_judilibre.decision (…) FROM STDIN`) ; les tables de préparation temporaires restent dans
   `pg_temp`.
4. Partagé avec les tables techniques (`alex_mcp`) : **`search_outbox` seulement** (un seul mécanisme de file pour l'indexeur ; contrainte
   `kind` étendue à `'judilibre'`). **Pas `import_run`**, pensé pour les archives DILA (`archive` unique,
   `archive_ts` tiré du nom de fichier) : JUDILIBRE a sa table `alex_mcp_judilibre.run`.
5. Conséquences pratiques : taille du schéma mesurable d'une requête
   (`SELECT pg_size_pretty(sum(pg_total_relation_size(c.oid))) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'judilibre'`),
   sauvegarde / restauration séparées (`pg_dump -n judilibre`), retrait par `DROP SCHEMA judilibre CASCADE`.
   Après un tel retrait, Flyway considère V4 comme appliquée : recréer le schéma demande une **nouvelle**
   migration, pas de rejouer V4.
6. Limite : le schéma isole les noms, pas les ressources (même base, même WAL, mêmes `shared_buffers`). Une
   base séparée isolerait davantage mais casserait le partage de `search_outbox` ; non retenu tant que tout tourne sur poney.

Principes : on stocke la réponse **brute** (`resolve_references=false`, clés et non libellés) pour pouvoir la
re-sérialiser fidèlement et suivre les évolutions de l'API ; on **extrait en colonnes** ce qui sert à filtrer,
trier, compter. Les libellés viennent de `alex_mcp_judilibre.taxonomy` à la volée (`resolve_references=true`).

```sql
CREATE SCHEMA judilibre;

CREATE TABLE alex_mcp_judilibre.run (                       -- un passage : import complet ou delta
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    kind          text        NOT NULL CHECK (kind IN ('FULL', 'DELTA', 'CHECK')),
    status        text        NOT NULL CHECK (status IN ('RUNNING', 'PAUSED', 'DONE', 'FAILED')),
    started_at    timestamptz NOT NULL DEFAULT now(),
    finished_at   timestamptz,
    created       integer,                         -- décisions ajoutées / mises à jour / supprimées
    updated       integer,
    deleted       integer,
    calls         integer,                         -- appels PISTE et octets reçus pendant le passage
    bytes         bigint,
    error         text
);

CREATE TABLE alex_mcp_judilibre.decision (
    id                  text PRIMARY KEY,          -- id JUDILIBRE (ObjectId 24 hex)
    jurisdiction        text NOT NULL,             -- cc / ca / tj / tcom / cph
    location            text,                      -- siège (ca, tj, tcom, cph)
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
    source              text,                      -- dila / jurinet / jurica / juritj / …
    decision_date       date,                      -- dates aberrantes conservées telles quelles
    update_date         date,
    update_datetime     timestamptz,
    particular_interest boolean NOT NULL DEFAULT false,
    partial             boolean NOT NULL DEFAULT false,
    to_be_deleted       boolean NOT NULL DEFAULT false,
    file_types          text[] NOT NULL DEFAULT '{}', -- pour withFileOfType
    summary             text,
    text                text COMPRESSION lz4,      -- texte intégral pseudonymisé
    doc                 jsonb COMPRESSION lz4 NOT NULL, -- la réponse complète SAUF text (zones, visa,
                                                       -- rapprochements, contested, forward, timeline,
                                                       -- titlesAndSummaries, files, legacy…)
    fetched_at          timestamptz NOT NULL DEFAULT now(),
    seen_run_id         bigint                     -- mark-and-sweep des réimports complets
);
CREATE INDEX decision_juri_date_idx ON alex_mcp_judilibre.decision (jurisdiction, decision_date);
CREATE INDEX decision_update_idx    ON alex_mcp_judilibre.decision (update_datetime);
CREATE INDEX decision_ecli_idx      ON alex_mcp_judilibre.decision (ecli);
CREATE INDEX decision_numbers_idx   ON alex_mcp_judilibre.decision USING gin (numbers);

CREATE TABLE alex_mcp_judilibre.taxonomy (                         -- instantané de /taxonomy, rafraîchi chaque semaine
    id            text NOT NULL,                   -- chamber, location, solution…
    context_value text NOT NULL DEFAULT '',        -- juridiction ('' = sans contexte)
    key           text NOT NULL,
    value         text NOT NULL,
    PRIMARY KEY (id, context_value, key)
);

CREATE TABLE alex_mcp_judilibre.slice (                            -- tranches de l'import complet (reprise + contrôle)
    run_id        bigint NOT NULL REFERENCES alex_mcp_judilibre.run(id),
    jurisdiction  text   NOT NULL,
    date_start    date   NOT NULL,
    date_end      date   NOT NULL,
    status        text   NOT NULL CHECK (status IN ('PENDING','RUNNING','DONE','FAILED')),
    next_batch    text,                            -- curseur de reprise (query string renvoyée par /scan)
    expected      integer,                         -- total annoncé par le 1er lot de /scan
    received      integer NOT NULL DEFAULT 0,
    error         text,
    PRIMARY KEY (run_id, jurisdiction, date_start)
);

CREATE TABLE alex_mcp_judilibre.history (                          -- journal brut de /transactionalhistory (idempotent)
    id      text        NOT NULL,
    action  text        NOT NULL CHECK (action IN ('created','updated','deleted')),
    at      timestamptz NOT NULL,
    applied boolean     NOT NULL DEFAULT false,
    PRIMARY KEY (id, action, at)
);

CREATE TABLE alex_mcp_judilibre.sync_state (                       -- une ligne
    singleton           boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    history_date        timestamptz,               -- dernière opération appliquée
    last_delta_ok_at    timestamptz,               -- fin du dernier delta réussi (repli au-delà de 7 jours, §9)
    last_full_run_id    bigint,
    last_check_at       timestamptz,
    full_paused_until   timestamptz,               -- pause quota de l'import complet
    full_paused_reason  text,                      -- daily_calls / daily_bytes / 429 / reserve…
    delta_paused_until  timestamptz,               -- pause quota du delta et des contrôles
    delta_paused_reason text
);

CREATE TABLE alex_mcp_judilibre.tombstone (                        -- décisions supprimées par JUDILIBRE
    id          text PRIMARY KEY,
    deleted_at  timestamptz NOT NULL               -- date de l'opération « deleted » de /transactionalhistory
);                                                 -- conservée indéfiniment (≈ quelques Mo) : garde-fou contre toute réapparition

CREATE TABLE alex_mcp_judilibre.stats_snapshot (                   -- résultat de chaque contrôle /stats (hebdomadaire, fin d'import)
    checked_at    timestamptz NOT NULL,
    jurisdiction  text        NOT NULL,
    year          integer     NOT NULL,            -- année de decision_date ; 0 = date absente
    remote_count  integer     NOT NULL,            -- /stats?jurisdiction=<j>&keys=year
    local_count   integer     NOT NULL,            -- count(*) dans alex_mcp_judilibre.decision au même moment (règle de comptage : §9)
    tolerance     integer     NOT NULL DEFAULT 0,  -- écart admis : 0 pour les années passées, opérations non encore synchronisées pour l'année en cours
    PRIMARY KEY (checked_at, jurisdiction, year)
);

CREATE TABLE alex_mcp_judilibre.quota_usage (                      -- consommation par jour UTC et par commande
    day             date NOT NULL,
    scope           text NOT NULL CHECK (scope IN ('full', 'delta')),
    calls           integer NOT NULL DEFAULT 0,
    bytes           bigint  NOT NULL DEFAULT 0,
    last_rate_limit jsonb,                         -- dernier x-rate-limit reçu, toutes fenêtres
    PRIMARY KEY (day, scope)
);
```

Plus, dans `alex_mcp` : `search_outbox.kind` accepte `'judilibre'` (`doc_id` = id JUDILIBRE) ; suppression →
ligne d'outbox aussi (l'indexeur supprime le document ES absent de Postgres). `import_run` n'est pas modifié.
`seen_run_id` et `slice.run_id` référencent `alex_mcp_judilibre.run`.

**Règles d'écriture de `alex_mcp_judilibre.decision`** (communes à l'import complet, au delta et au rejeu) :

- **Jamais de régression** : l'upsert n'écrase une ligne que si la version reçue n'est pas plus ancienne :
  `ON CONFLICT (id) DO UPDATE … WHERE EXCLUDED.update_datetime >= decision.update_datetime OR
  decision.update_datetime IS NULL`. Un lot de `/scan` récupéré avant une mise à jour ne défait donc pas ce que
  le delta a écrit.
- **Jamais de résurrection** : une décision présente dans `alex_mcp_judilibre.tombstone` avec `deleted_at` postérieur à
  l'heure de récupération du lot n'est **pas** insérée. Si JUDILIBRE la republie ensuite (opération `created`
  ou `updated` plus récente que `deleted_at`), le delta retire la pierre tombale et l'insère.
- **Suppression** : `DELETE` de `alex_mcp_judilibre.decision` + ligne dans `alex_mcp_judilibre.tombstone` dans la même transaction
  (+ outbox si `ALEX_MCP_JUDILIBRE_INDEX=true`).

**Archive de rejeu** (comme les tar.gz DILA) : chaque lot reçu est aussi écrit tel quel en NDJSON gzip dans
`$ALEX_MCP_DATA_DIR/judilibre/<run>/<juridiction>/<tranche>-<n>.ndjson.gz` (estimé ≈ 8 Go ; **mesuré : 6,2 Go**, ≈ 2,7 Ko / décision). Un `reimport
judilibre` reconstruit Postgres sans appeler l'API : il rejoue l'archive du dernier import complet **puis**
celles des deltas suivants, avec les mêmes règles d'écriture, et applique `alex_mcp_judilibre.tombstone` à la fin
(aucune décision supprimée ne réapparaît). `purge.txt` ne sert au rejeu que si la table des pierres tombales
est vide (schéma recréé) : sinon il supprimerait à tort une décision supprimée puis republiée. Rétention, pour ne pas garder indéfiniment des décisions retirées
(par exemple pour une erreur d'occultation) :

- archives d'un import complet : **remplacées** par celles de l'import complet suivant ;
- archives de deltas : purgées après 90 jours ;
- à chaque suppression, l'id est ajouté à `$ALEX_MCP_DATA_DIR/judilibre/purge.txt` ; une passe hebdomadaire
  réécrit les fichiers d'archive qui contiennent un id de cette liste, sans les lignes concernées.

**Sauvegarde** : poney n'a pas de sauvegarde de ses données (`DEPLOY.md`). Le schéma `alex_mcp_judilibre` (19 Go mesurés) n'en
demande pas de propre : il se reconstruit depuis les archives (`reimport judilibre`) ou par un nouvel import
complet (≈ 1 h 37 mesurées). Si une sauvegarde Postgres est mise en place, l'exclure (`pg_dump -N judilibre`).

**Lien avec les jeux DILA CASS / CAPP déjà importés** : ne pas fusionner en v1. Les identifiants diffèrent
(JURITEXT vs ObjectId) ; jointure possible par `ecli` et `numbers`. Décision à prendre après la bascule en `local` (phase B4 du plan) :
JUDILIBRE est un sur-ensemble pour `cc` (source `dila` incluse), donc CASS pourrait être retiré.

## 6. Elasticsearch : index `<prefix>_judilibre`

Un seul index (alias `<prefix>_judilibre` → `<prefix>_judilibre_<horodatage>`, même mécanique de bascule que
`decisions`), **2 shards primaires**, 0 réplique, `index.codec: best_compression`, analyseurs `fr` / `fr_exact`
/ normaliseur `folded` repris de `elasticsearch/decisions.json`. `dynamic: strict`.

| Champ ES | Type | Sert à |
|---|---|---|
| `id`, `jurisdiction`, `location`, `chamber`, `formation`, `type`, `solution`, `solution_alt`, `publication`, `source`, `nac`, `ecli`, `portalis`, `file_types` | `keyword` | filtres `/search`, agrégations `/stats` |
| `number`, `numbers` | `keyword` (normaliseur `folded`) | recherche par numéro de pourvoi / RG |
| `decision_date`, `update_date` | `date` (`strict_date_optional_time\|\|yyyy-MM-dd`) | filtre de dates, tri `date`, `/stats` year/month |
| `particular_interest`, `partial`, `to_be_deleted` | `boolean` | filtres, exclusion |
| `pub_rank` | `byte` | tri `scorepub` (b > r > l > c > autres, à étalonner) |
| `theme` | `keyword` | filtre `theme` (matière) |
| `themes` | `text` fr + `.exact` | champ de recherche `themes` (titrage) |
| `summary` | `text` fr + `.exact` | champ `summary` |
| `visa` | `text` `fr_folded` (sans racinisation, document v4) + `.exact` | champ `visa` (= outil `judilibre_citant_article`) |
| `introduction`, `expose`, `moyens`, `motivations`, `dispositif`, `annexes`, `hors_zone` | `text` fr + `.exact`, `index_options: offsets`, `copy_to: text_exact` | champs de recherche par zone, surlignage |
| `text_exact` | `text` `fr_exact` (copie des zones, ni stocké ni surligné) | `operator=exact` sur le texte entier, comme `text.exact` de JUDILIBRE (traduction v3) |
| `titlesAndSummaries` | `text` fr | recherche dans les titrages/sommaires multiples |

Choix structurants :

- **Le texte n'est indexé qu'une fois, découpé par zone** (`zones` donne les segments `start/end` ;
  le texte hors zone va dans `hors_zone`). `field` vide ou `text` = `combined_fields` sur toutes les zones +
  `hors_zone`. Pas de champ `text` séparé → pas de double indexation (≈ -30 % d'index).
- `_source` contient les champs texte (nécessaires au surlignage) et les métadonnées courtes de
  `decisionShort` ; **pas** `contested`, `timeline`, `rapprochements`, `doc` : `/decision` est servi depuis
  Postgres, `/search` entièrement depuis ES.
- `index_options: offsets` sur les zones : surlignage sans ré-analyse (certaines décisions dépassent
  `highlight.max_analyzed_offset` = 1 M de caractères).
- `refresh_interval: -1` pendant la construction, `1s` ensuite.

**Traduction réalisée (B3, `SearchTranslation`, version 1)**, calquée sur la requête que JUDILIBRE exécute
lui-même : chaque réponse live de `/search` la montre dans `searchQuery` (relevé le 2026-12-24 sur huit
variantes). Elle remplace le tableau prévu ci-dessous là où ils diffèrent :

| Paramètre | JUDILIBRE (relevé) | Copie locale |
|---|---|---|
| `query` | `simple_query_string` sur `text`, OR par défaut, AND si `operator=and` | idem sur les zones + `hors_zone` (le texte indexé une fois) |
| `operator=exact` | `"<query>"` sur `text.exact`, AND, sans flou | idem sur `text_exact` (v3), surligné dans les `.exact` des zones |
| `field` | `summary^10`, `themes^10`, `visa^10`, `zoneMotivations^6`, `zoneDispositif^6`, `zoneExpose^3`, `zoneMoyens^3`, `zoneIntroduction^2`, `zoneAnnexes^2`, `text` | mêmes poids sur nos champs |
| `theme` | valeurs ajoutées à la requête, champ `themes^10` seul | idem |
| numéro de pourvoi | filtre `wildcard number *<chiffres>`, pas de requête texte | `wildcard number_digits` |
| `jurisdiction` absente | `cc` | `cc` |
| classement | `function_score` (×5) : b ×50, r ×10, c ×5, l ×2, n ×0,1, juridictions autres que cc ×0,1 ; `score_mode max`, `boost_mode multiply` ; sans requête texte, pas de pondération | idem (sans `lowInterest`, absent de nos données) |
| tri | `_score` puis `decision_date` desc ; `sort=date` : `decision_date` selon `order` | idem |
| score servi | rapporté au meilleur (le premier vaut 1) | idem |
| surlignage | `text` (ou les champs demandés, sauf `themes`) | zones regroupées sous `text`, ou par champ |
| `relaxed` | vrai quand une requête texte ne trouve rien ; une requête `operator=and` sans résultat est alors relancée en `or` et sert ces résultats | idem (v4) |

**Version 2 (2026-12-24)**, mesurée hors trafic : 22 requêtes envoyées une fois au live (réponses gardées sur
poney, `/root/parity/live`), rejouées sur une API temporaire en mode `local` branchée sur l'index réel, recouvrement
de la première page parmi les ids live présents dans la copie :

| Catégorie | v1 | v2 | Correction |
|---|---:|---:|---|
| texte | 0,26 | **0,73** | le texte entier noté comme un seul champ (`combined_fields`, BM25F sur les zones) au lieu d'un `simple_query_string` champ par champ ; les totaux étaient déjà égaux (mêmes décisions, autre ordre) |
| filtres | 0,00 | **1,00** | sans `query`, JUDILIBRE ne renvoie rien (total 0), quels que soient les filtres : reproduit |
| numero | 1,00 | 1,00 | — |
| visa | 0,37 | **0,63** | JUDILIBRE indexe le visa **avec son HTML** (liens Légifrance) : le jeton d'URL `tab_selection` y trouve 66 548 décisions ; les URL allongent le champ et font baisser le score des visas récents. Le document indexe désormais le visa brut (`document_version` 2) ; mesuré le 2026-12-25 après la reconstruction (2 294 478 documents, 30,8 Go). Reste un écart sur `operator=exact` : 240 décisions trouvées contre 118 au live |

Autres règles du live relevées et reproduites : `sort=date` n'est appliqué que si `order` est fourni (sinon
tri par score) ; `operator=exact` est une phrase sur les `.exact` pour `text` et les zones (sans poids), mais un
simple AND pondéré pour `visa`, `summary` et `themes`. Reste l'ordre des ex æquo d'un tri par date (ordre
interne de l'index, non reproductible).

*Traduction v3 (2026-12-25) : la phrase exacte.* Deux écarts trouvés sur huit requêtes `operator=exact` mises en
cache (`bail commercial`, `faute inexcusable`, `trouble anormal de voisinage`, `perte de chance`, `rupture
brutale`, `clause abusive`, `vice cache` en cour d'appel, `licenciement pour faute grave` à la chambre sociale) :

*Traduction v4 (2026-12-29) : l'assouplissement.* Le shadow v3 montrait 7 des 11 pires écarts sans aucun
résultat local : des questions longues en langage naturel avec `operator=and` (« obligation de conseil information
prestataire informatique client profane »). JUDILIBRE, quand la requête AND ne trouve rien, la relance en OR et
répond `relaxed: true` (relevé en direct : 64 530 décisions) ; la copie se contentait de dire `relaxed` avec 0
résultat. Elle relance désormais en `or` (`SearchTranslation.relaxed`) : 64 531 décisions, les quatre premières
identiques au live. L'écho de la requête garde l'opérateur demandé ; le shadow compare les ids assouplis.

- **les accents** : le `.exact` de JUDILIBRE met en minuscules mais **garde les accents**. « vice cache » en cour
  d'appel : 20 décisions au live, 6 022 chez nous ; exactement 20 de nos 6 022 contiennent l'orthographe sans
  accent (casse ignorée). `fr_exact` n'a plus `asciifolding` ;
- **le classement** : JUDILIBRE note la phrase sur un seul champ, tout le texte (fréquence de la phrase, longueur
  du texte entier) ; nous la notions sur sept champs, le meilleur l'emportant (recouvrement moyen 0,49). Nouveau
  champ `text_exact` (copie des zones par `copy_to`), la phrase n'y est cherchée qu'une fois.

Validé avant la reconstruction par une simulation sur poney (BM25 de la phrase sur le texte entier lu dans
Postgres, sans accents gommés, poids de publication ; l'idf, commun à toutes les décisions d'une requête, ne
change pas l'ordre) : recouvrement **0,49 → 0,95**, même première décision que le live sur les huit, totaux égaux.
`document_version` 3 : la mise en production reconstruit l'index.

**Mesuré sur l'index réel** (2026-12-25, v0.7.0, reconstruction de 2 297 745 documents en 49 min) : `exact`
**0,96** (simulation 0,95), même première décision et mêmes totaux sur les huit requêtes ; les autres catégories
inchangées (texte 0,77, visa 0,63, numéro et filtres 1,00). L'index passe de 30,8 à **38,5 Go** (+7,7 Go pour
`text_exact`) ; disque de poney à 28 %.

*Visa sans racinisation (document v4, 2026-12-25).* L'écart du visa exact (`article L. 452-1 du code de la securite
sociale` : 240 décisions contre 118 au live) ne venait pas du découpage de « 452-1 » : JUDILIBRE le coupe aussi en
`452` et `1`. Il venait de la racinisation : `light_french` ramène « articles » et « article » à `articl`, le live
non. Sur nos 240 visas, ceux qui contiennent tous les mots de la requête tels quels (minuscules, accents gommés,
mots vides ignorés) sont **exactement 118**, et ce sont eux qui portent les dix premières décisions du live. Le
visa est donc analysé par `fr_folded` (élision, minuscules, `asciifolding`, mots vides, sans racinisation) ;
`document_version` 4 reconstruit l'index.

`mappings._meta.document_version` : changer la façon de construire les documents sans changer les champs
fait aussi reconstruire l'index par le `sync` suivant (`SearchIndexer.mappingOutdated`).

Les champs `decisionShort` des résultats sont lus dans `alex_mcp_judilibre.decision.doc` par clé primaire (≤ 50 ids) :
exactement ce que JUDILIBRE a envoyé. Écarts du live à son propre schéma, reproduits : `solution` absente (cph),
`nac`, `portalis`… à `null`, `titlesAndSummaries` en tableau, `query` de `/stats` en tableaux.

Traduction prévue avant la réalisation :

| Paramètre | Requête ES |
|---|---|
| `query` + `operator=or/and` | `combined_fields` (ou `multi_match` sur les champs de `field`) avec `operator` |
| `operator=exact` | phrase sur `text_exact` pour le texte entier, sur les sous-champs `.exact` pour une zone |
| `query` ressemblant à un numéro (`\d{2}-\d{2}\.\d{3}`, RG…) | `should` supplémentaire `term` sur `numbers` (boost fort) |
| `field` | liste des champs ES (table ci-dessus ; `text` = toutes les zones) |
| `type, theme, chamber, formation, jurisdiction, location, publication, solution, withFileOfType, particularInterest` | `filter` `terms` / `term` ; **`jurisdiction` vide = `cc`** (comportement de l'API à reproduire) |
| `date_start/date_end` | `range` sur `decision_date` |
| `sort=score` | `_score` ; `sort=scorepub` : `function_score` (multiplication par une fonction de `pub_rank`) ; `sort=date` : `decision_date` + `order` |
| `page`, `page_size` | `from/size`, `page_size` ≤ 50, `(page+1)*page_size` ≤ 10 000 (mêmes limites que l'API) |
| réponse | `decisionShort` + `score` + `highlights` (`<em>`, une entrée par champ) ; `total`, `next_page`, `previous_page`, `took`, `max_score`, `relaxed` |
| `resolve_references=true` | remplacement clé → libellé via `alex_mcp_judilibre.taxonomy` (cache mémoire) |

`/decision?id=&query=` : Postgres (texte + `doc`), `text_highlight` produit par une requête ES `ids` +
surlignage sur les zones si `query` est fourni. `/stats` : agrégations ES (`terms` / `date_histogram`) ; les
statistiques de requêtes de l'API ne sont pas reproductibles (renvoyer vide). `/taxonomy` : `alex_mcp_judilibre.taxonomy`.
`/healthcheck` : état local (Postgres + ES + fraîcheur de la dernière synchro).

Le classement exact de JUDILIBRE n'est pas reproductible (pondérations internes inconnues) : on vise une
parité **mesurée** (mode `shadow`, §11), pas une identité.

Réalisation (phase B2, `elasticsearch/judilibre.json`, `search/JudilibreDocument.java`) :

- Le document est construit depuis la ligne `alex_mcp_judilibre.decision` : métadonnées depuis les colonnes (clés,
  pas libellés), zones découpées dans `text` selon `doc.zones` (décalages rognés au texte, segments multiples
  joints, chevauchements comptés une fois pour `hors_zone`), `visa` et `titlesAndSummaries` depuis `doc`
  (HTML des liens Légifrance retiré des titrages ; gardé dans `visa` depuis la version 2 des documents, comme
  JUDILIBRE), `pub_rank` depuis la colonne `publication` (b 4, r 3, l 2, c 1, sinon 0).
- **`theme` (keyword) n'est pas indexé, et n'en a pas besoin** (tranché en B3) : JUDILIBRE ne s'en sert pas
  comme filtre ; il ajoute les valeurs de `theme` à la requête et cherche dans `themes^10` (voir ci-dessous).
- `number_digits` (ajouté en B3) : les chiffres des numéros, pour la recherche par numéro de pourvoi
  (`wildcard *chiffres`, comme JUDILIBRE). `SearchIndexer` reconstruit tout index dont le mapping diffère de
  sa définition (sinon `dynamic: strict` ferait échouer le `sync`) : le premier `sync` après le déploiement de B3
  reconstruit `legi_judilibre` (≈ 41 min).
- Mesuré en local sur 4 695 vraies décisions (cc, ca, tj, tcom, cph) : mapping strict accepté pour toutes,
  **98,8 Mo d'index, soit ≈ 1,3 × le texte brut** (75,7 Mo) ; projeté sur poney (≈ 25 Go de texte) :
  **≈ 30 – 35 Go**. *Construction réelle sur poney (2026-12-24, v0.4.0) : 2 294 087 documents en 41 min,
  **40,7 Go** juste après la construction.* L'index des articles était passé de 2,4 à 3,4 Go après sa
  reconstruction en B1, puis revenu à 2,4 Go une fois compacté par ES : la taille JUDILIBRE devrait baisser
  de même, à remesurer dans quelques jours.
- Morceaux de 1000 décisions (au lieu de 5000) : ≈ 16 Mo de texte en mémoire par morceau dans l'importeur.
- Le `sync` nocturne met à jour les index **après** le delta JUDILIBRE (avant B2, il les mettait à jour avant) :
  une décision modifiée ou supprimée dans la nuit l'est aussi dans ES au même passage. `judilibre-full` réussi
  et `reimport judilibre` mettent aussi l'index à jour (reconstruction complète après un rejeu) ; le rejeu
  met en file les suppressions des pierres tombales.

## 7. Volumes de stockage

### État de poney avant JUDILIBRE (mesuré le 2026-12-23)

| | Taille |
|---|---|
| `/` (RAID `md1`, ext4) | 437 Go : **47 Go utilisés, 368 Go libres** (`df` : 12 % ; vu par ES, qui compte les 22 Go réservés à root : 69 Go, 16 %) |
| `/opt/alex/alex_mcp/data/postgres` | 19 Go (base 12 Go, le reste ≈ WAL, `max_wal_size=8GB`) |
| `/opt/alex/alex_mcp/data/elasticsearch` | 4,4 Go |
| `/opt/alex/alex_mcp/data/dila` (archives) | 2,0 Go |
| Images Docker | 17,9 Go (+ 2,1 Go de cache de build récupérable) |
| Mémoire | 31 Go, **15 Go disponibles** (partagés avec PianoML et l'OCR) ; ES : `ES_HEAP=3g`, `ES_MEM_LIMIT=6g` dans `/opt/alex/alex_mcp/.env` (relevé le 2026-12-24 : la valeur de 1 Go notée ici le 2026-12-23 était celle du défaut de `docker-compose.yml`) |

### Étalon : les décisions CASS + CAPP déjà importées

220 k décisions : **Postgres 1,4 Go (≈ 6 Ko / décision), ES 1,8 Go (≈ 8 Ko / décision)**. Une décision
JUDILIBRE est ≈ 1,3 fois plus lourde (16 Ko de JSON contre ≈ 12 Ko).

### JUDILIBRE : mesuré après l'import complet (2026-12-24), ES encore estimé

2 294 087 décisions importées, soit exactement le total de `/stats` pour chaque juridiction (cc 572 436,
ca 666 635, tj 821 645, tcom 231 123, cph 2 248) ; contrôle de fin d'import sans écart.

| Poste | Estimé | **Mesuré** | Croissance / an (≈ +600 k) |
|---|---:|---:|---:|
| JSON téléchargé (sans gzip côté API) | ≈ 37 Go | **30,3 Go** (≈ 13 Ko / décision) | — |
| Archives NDJSON.gz de rejeu | ≈ 8 Go | **6,2 Go** (≈ 2,7 Ko / décision) | ≈ +1,6 Go |
| Postgres, schéma `alex_mcp_judilibre` | ≈ 18 Go | **19 Go** (≈ 8,6 Ko / décision) : table 3,7 Go, TOAST (texte lz4, `doc` jsonb) 15 Go, index 0,45 Go ; autres tables < 2 Mo | ≈ +5 Go |
| Elasticsearch (zones fr + `.exact` + offsets, `_source` best_compression, keywords) | **≈ 25–30 Go** | **40,7 Go** (≈ 18 Ko / décision), juste après la construction du 2026-12-24 (41 min), avant tout compactage | ≈ +11 Go |
| **Total permanent** | ≈ 56 Go | **25 Go hors ES**, ≈ 50–55 Go avec ES | **≈ +15 Go** |
| Pic pendant une reconstruction ES (ancien + nouvel index) | ≈ +30 Go temporaires | — | |

Sur le disque de poney : `/` est passé de 47 à **74 Go utilisés (18 %, 341 Go libres)** ;
`/opt/alex/alex_mcp/data/postgres` de 19 à 39 Go (base `legi` 12 → 30 Go, le reste WAL) ; `/opt/alex/alex_mcp/data/judilibre`
6,2 Go. La TOAST domine : c'est le texte intégral, qu'on ne peut pas réduire sans perdre la source de l'index.

### Taux d'occupation et horizon

| | Go utilisés | `df` | Vu par ES |
|---|---:|---:|---:|
| Avant JUDILIBRE (2026-12-23) | 47 | 12 % | 16 % |
| **Après l'import complet, sans ES (mesuré 2026-12-24)** | **74** | **18 %** | ≈ 22 % |
| Avec l'index ES (phase B2, estimé) | ≈ 102 | ≈ 25 % | ≈ 28 % |
| Pic pendant une reconstruction ES | ≈ 132 | ≈ 32 % | ≈ 35 % |
| Fin 2027 | ≈ 117 | ≈ 28 % | ≈ 32 % |

Seuil pratique : le **filigrane bas d'ES (85 %)** — au-delà, ES n'alloue plus de shards ; à 95 %, index en
lecture seule. Il faut que données + une copie de l'index ES tiennent sous 85 % de 437 Go ≈ **371 Go**.

| Hypothèse de croissance | Seuil atteint dans |
|---|---|
| Stable (+15 Go/an) | ≈ 10 ans |
| +20 %/an (cph qui démarre, tj en hausse) | ≈ 6 ans |
| Volume annuel doublé (ouverture de nouvelles juridictions, ex. pénal de première instance) | ≈ 4 ans |

Hypothèse : le reste de poney (PianoML, OCR, images) reste stable — **non vérifié**, faute d'historique ;
suivre `df` mensuellement. Le disque n'est pas la contrainte à court terme : **la mémoire l'est**.

Leviers si le disque manque : retirer `.exact` des zones (`exact` fait alors une phrase sur l'analyseur
racinisé : ≈ -12 Go ES) ; retirer `offsets` (≈ -3 Go, surlignage plus lent) ; purger les archives de rejeu ;
`docker builder prune` (2 Go).

Mémoire : passer `ES_HEAP` à 3 Go, ajuster `mem_limit` d'ES dans `docker-compose.prod.yml`, laisser ≥ 8 Go
de cache disque à ES ; à valider avec les autres services de l'hôte avant la phase B2.

## 8. Comparaison avec Légifrance (LEGI)

| | LEGI (DILA) | JUDILIBRE |
|---|---|---|
| Accès | fichiers : dump complet tar.gz + delta quotidien, sans authentification ni quota | API REST PISTE (OAuth), 1 M appels/jour, 20/s |
| Unité | article / section / texte, versionnés (chronologie, `versions`) | décision, une seule version, mais **mises à jour** (ré-pseudonymisation) et **suppressions** |
| Volume | 1,85 M articles, 250 k sections, 155 k textes | 2,29 M décisions |
| Taille moyenne | ~1–2 Ko de HTML par article | ~16 Ko de JSON par décision (×10) |
| Source brute | 1,26 Go tar.gz (≈ 10 Go de XML) | **30,3 Go de JSON mesurés (6,2 Go en NDJSON.gz)**, pas d'archive officielle |
| Croissance | faible (modifications de textes) | ≈ +600 k décisions/an (tj, ca, tcom ; cph démarre) |
| Postgres | **≈ 10,5 Go mesurés** (`article` 4,9 Go, `lien` 3,8 Go, `structure_item` 0,8 Go…) | **19 Go mesurés** (`decision`, dont 15 Go de TOAST) |
| Elasticsearch | **2,5 Go mesurés** (`legi_articles` 2,4 Go, `legi_textes` 59 Mo) | ≈ 25–30 Go |
| Reconstruction ES | < 2 min 30 avant B1 ; ≈ 7 min 30 pour les trois index après B1 (par morceaux, avec reprise) | 30 – 60 min (à mesurer en B2) |
| Import complet | depuis le dump sur disque | **≈ 1 h 37 mesurées** de téléchargement (API, 2 628 appels) |
| Mise à jour | appliquer les deltas dans l'ordre (`public.import_run`) | `/transactionalhistory` (curseur, page valable 1 min) + `/decision` par id |
| Contrôle d'exhaustivité | implicite (dump complet) | **explicite** : `/stats` par juridiction × année vs comptes locaux |
| Rejeu | archives DILA conservées | archives NDJSON.gz produites par nous |
| Contrainte légale | Licence Ouverte | Licence Ouverte + art. L. 111-13 COJ : interdiction de réidentifier et de profiler les magistrats et greffiers → pas d'agrégation par nom, suppressions appliquées sous 24 h |

Conséquence : JUDILIBRE pèsera **≈ 3,5 fois** LEGI sur disque (19 Go mesurés + ≈ 25–30 Go d'ES, contre 13 Go, hors archives) et
grossit vite ; c'est le dimensionnement de l'hôte (la mémoire d'abord), pas le quota PISTE, qui décide.

## 9. Synchronisation

### Import complet (`importer judilibre-full`)

1. Créer une ligne `alex_mcp_judilibre.run` (FULL) ; rafraîchir `alex_mcp_judilibre.taxonomy`.
2. Construire les tranches : pour chaque juridiction, `/stats?jurisdiction=<j>&keys=year` → une tranche par
   année ; pour toute année au-delà de 50 000 décisions, une tranche par mois (les douze mois, sans appel
   `/stats` supplémentaire : la somme est contrôlée au point 4). Plus deux tranches de bord : `0001-01-01 … 1949-12-31` (dates anciennes ou
   aberrantes) et `<demain> … 9999-12-31` (dates futures, fautes de saisie).
3. Pour chaque tranche `PENDING`/`FAILED` (2 en parallèle) :
   `/scan?jurisdiction=<j>&date_type=creation&order=asc&date_start=…&date_end=…&batch_size=1000`, puis suivre
   `next_batch` jusqu'à liste vide. Pour chaque lot : archive NDJSON.gz → `COPY` dans une table temporaire →
   upsert selon les **règles d'écriture** du §5 (pas de régression, pas de résurrection ; `seen_run_id` = run
   même quand la ligne n'est pas réécrite parce que plus récente) → mise à jour de
   `alex_mcp_judilibre.slice.next_batch/received` dans la même transaction. Le verrou (§4, règle 10) est rendu entre deux
   tranches si un `sync` l'attend.
4. Contrôle : en fin de tranche, `received` < `expected` → la tranche repasse en `FAILED` et sera refaite en
   entier (des résultats ont manqué) ; `received` ≥ `expected` → `DONE` (des décisions publiées pendant le
   scan) ; l'égalité fine est vérifiée par le contrôle `/stats`, avec sa tolérance. Si toutes les tranches sont
   justes mais que `total_decisions` dépasse leur somme (décisions **sans date**, invisibles pour les filtres
   de date) : un scan **sans filtre de date** de la juridiction concernée (≈ 600 appels au pire, une fois),
   qui n'insère que les ids absents.
5. Si tout est `DONE` et cohérent : **mark-and-sweep** — supprimer les décisions non vues par ce run **et**
   récupérées avant son démarrage (`seen_run_id IS DISTINCT FROM run AND fetched_at < run.started_at`) ; celles
   que le delta a créées pendant l'import sont ainsi conservées. Puis, si `ALEX_MCP_JUDILIBRE_INDEX=true`,
   reconstruire l'index ES (nouvel index + bascule d'alias). Au **premier** import complet, initialiser
   `history_date` à la date de début du run.

### Delta quotidien (`importer sync judilibre`, ajouté au timer nocturne)

1. `/transactionalhistory?date=<history_date>&page_size=500`, suivre `next_page` **immédiatement** (validité 1 min) ;
   tout insérer dans `alex_mcp_judilibre.history` (idempotent).
2. Réduire à la dernière action par id. `deleted` → suppression (§5 : `DELETE` + `alex_mcp_judilibre.tombstone` + outbox
   si index). `created/updated` → `/decision?id=…` (4 appels/s) → upsert selon les règles d'écriture du §5
   (retire la pierre tombale si l'opération est plus récente qu'elle) ; une réponse 404 vaut suppression.
3. Avancer `alex_mcp_judilibre.sync_state.history_date` seulement après commit, puis `last_delta_ok_at` ;
   `search-sync` applique l'outbox (si index).
4. **Repli si l'historique ne remonte pas assez loin** (profondeur de `/transactionalhistory` inconnue) : si
   `last_delta_ok_at` date de plus de 7 jours, ou si l'API refuse la `date`, rescanner par `/scan` les décisions
   mises à jour depuis (`date_type=update`, `date_start` = jour de `last_delta_ok_at`, tranches par juridiction)
   avec les mêmes règles d'écriture, puis reprendre l'historique à partir de maintenant. Les suppressions de la
   période manquée ne sont pas rattrapées par ce repli : le contrôle `/stats` (point 5) les signale par un écart,
   corrigé par re-scan et mark-and-sweep de la tranche.
5. Chaque dimanche, dans le `sync` : rafraîchir `alex_mcp_judilibre.taxonomy`, puis `/stats` par juridiction × année
   (≈ 5 appels) contre `SELECT jurisdiction, extract(year FROM decision_date), count(*)`, enregistré dans
   `alex_mcp_judilibre.stats_snapshot` :
   - années passées : égalité stricte (`tolerance = 0`) ;
   - année en cours : écart admis = nombre d'opérations `created` et `deleted` de `/transactionalhistory`
     postérieures à `history_date` pour cette juridiction (lu par un appel juste avant le contrôle ;
     `tolerance` enregistrée) — JUDILIBRE publie toute la journée, la copie se synchronise la nuit ;
   - **règle de comptage** des décisions `to_be_deleted` : fixée en phase A en comparant `/stats` aux comptes
     locaux avec et sans elles sur les années passées, puis écrite ici ;
   - écart hors tolérance → re-scan de la tranche (mark-and-sweep limité à la tranche, même condition que le
     point 5 de l'import complet).
   Le même contrôle, enregistré de la même façon, clôt chaque import complet.

Ces appels à `/stats` sont faits par **l'importeur**, avec son propre client et son budget (§4), quel que soit
le mode de l'API (`ALEX_MCP_JUDILIBRE_BACKEND`, §11) : en mode `live`, l'import, le delta et les contrôles
fonctionnent normalement. L'état de la copie se lit ensuite dans `alex_mcp_judilibre.stats_snapshot`, sans rappeler PISTE.

## 10. Reprise après arrêt et réindexation

Règle : après tout arrêt (plantage, redémarrage du conteneur ou de l'hôte, quota épuisé, déploiement), **on
relance la même commande** ; elle repart de son dernier point de reprise enregistré dans Postgres.

### Points de reprise par étape

| Étape | Point de reprise | À la reprise | Travail refait au pire |
|---|---|---|---|
| Téléchargement (`judilibre-full`) | `alex_mcp_judilibre.slice` : état + `next_batch`, mis à jour **dans la transaction** qui écrit le lot | tranches `DONE` sautées ; `RUNNING`/`FAILED` repartent de leur `next_batch` | 1 lot (1000 décisions), upsert idempotent |
| Delta (`sync judilibre`) | `alex_mcp_judilibre.sync_state.history_date`, avancé **après** commit | relit l'historique depuis cette date ; `alex_mcp_judilibre.history` idempotent, application rejouable | quelques secondes |
| Pause quota (par commande : import complet ou delta) | `alex_mcp_judilibre.sync_state.full_paused_until` / `delta_paused_until` + curseurs ci-dessus | sortie immédiate (code 75) avant `paused_until`, reprise des curseurs après (§4) | la requête refusée |
| File d'attente ES (`search-sync`) | `search_outbox` : ligne supprimée **après** l'acquittement ES, par `(doc_id, enqueued_at)` | rejoue le lot en cours | 1 lot (1000 documents) |
| Reconstruction ES (`reindex`) | `search_rebuild.last_key` (migration `V5__search_rebuild.sql`, phase B1) | continue dans le même index depuis `last_key` ; `sync` et `search-sync` reprennent aussi un rebuild interrompu **avant** de vider l'outbox | 1 morceau (5000 documents) |

Angle mort du téléchargement : `searchAfter` est sans instantané (pas de *point in time*), donc les décisions
déjà parcourues qui changent pendant l'import ne sont pas revues. Elles sont rattrapées parce que le delta
démarre à la **date de début** de l'import complet, pas à sa fin.

`next_page` de `/transactionalhistory` n'est valable qu'une minute : il n'est **jamais** un point de reprise.

### Défauts de `SearchIndexer` (corrigés en phase B1, utile aussi à LEGI)

*Corrigés le 2026-12-24 (phase B1), testés sur Postgres et Elasticsearch réels
(`SearchIndexerIntegrationTest`).* État du code avant B1 (`backend/src/main/java/fr/alex_app/mcp/search/SearchIndexer.java`) :

- `drainOutbox` (l. 182–222) **est déjà sûr** : suppression après acquittement, clé `(doc_id, enqueued_at)`,
  indexation idempotente par `_id`.
- `rebuild` (l. 132–180) est **tout ou rien** : curseur serveur unique dans une transaction ouverte pendant
  toute la reconstruction. Acceptable pour LEGI (< 2 min 30), pas pour JUDILIBRE (30–60 min).

| Défaut | Effet | Correctif |
|---|---|---|
| Pas de reprise | un arrêt à 40 min fait tout recommencer | **reconstruction par morceaux** : table `search_rebuild (kind, index, started, last_key, status)` ; lecture keyset `WHERE key > :last_key ORDER BY key LIMIT 5000` ; envoi bulk synchrone, attente de l'acquittement, puis enregistrement de `last_key` ; au redémarrage, si un rebuild `RUNNING` existe et que son index existe, on continue dedans |
| Index orphelins | le nouvel index n'est supprimé que sur échec bulk (l. 158) ; plantage, arrêt ou erreur JDBC le laissent sur le disque (jusqu'à 30 Go pour JUDILIBRE) | au démarrage : supprimer les index `<alias>_*` qui ne sont ni derrière l'alias ni le rebuild `RUNNING` |
| Course rebuild / sync | rien n'empêche un `reindex` manuel de croiser le `sync` nocturne (le service systemd n'empêche que deux `sync`) : un drain concurrent écrit un changement dans l'**ancien** index puis supprime sa ligne d'outbox ; si le rebuild a déjà dépassé ce document, le nouvel index ne l'aura jamais | **verrou Postgres** commun à toutes les commandes de l'importeur — **introduit dès la phase A** (§4, règle 10) ; B1 vérifie qu'il couvre aussi `reindex` et `search-sync` |
| Horodatage de l'outbox | `enqueued_at` = `now()` = début de la transaction : une transaction commencée avant le rebuild mais validée après sa lecture voit ses lignes purgées (l. 176) alors que son changement manque | `enqueued_at DEFAULT clock_timestamp()` et purge sur `enqueued_at < started` uniquement |

Pourquoi la reprise par morceaux reste correcte : toute décision modifiée après avoir été lue l'a été après
`started`, donc sa ligne d'outbox est postérieure à `started` et n'est pas purgée ; elle est réindexée par le
drain qui suit la bascule. Les suppressions suivent le même chemin.

Précisions de la réalisation (B1) :

- `started` est l'heure de **Postgres** (`clock_timestamp()`), comparée à `enqueued_at` : pas d'écart d'horloge
  entre l'importeur et la base.
- Ce qui garantit l'absence de perte, c'est le **verrou** : aucune transaction d'import ne peut être en cours
  pendant un rebuild, puisque toutes les commandes qui écrivent l'outbox le tiennent. `clock_timestamp()`
  n'est qu'une protection de plus (avec `now()`, une transaction ouverte avant `started` et validée après
  aurait des lignes « plus vieilles » que le rebuild).
- Le rebuild vide l'outbox **dans le même passage**, juste après la bascule : un rebuild repris après un arrêt
  applique ainsi les écritures faites entre l'arrêt et la reprise.
- Clés de morceau : `id` pour les articles et les textes (index partiels `… WHERE courant`), `(id, fond,
  texte_dir)` pour les décisions DILA (clé primaire) ; `last_key` est un tableau JSON.
- Erreurs : un document refusé par ES marque le rebuild `FAILED` et supprime l'index (une reprise échouerait
  encore) ; une erreur de transport le laisse `RUNNING`, pour la reprise.
- Index orphelins : supprimés au début de chaque `reindex`, `sync` ou `search-sync` (index `<alias>_*` ni
  derrière l'alias ni rebuild `RUNNING`). Suffixe horodaté à la milliseconde (deux rebuilds dans la même
  seconde ne se télescopent plus).

### Réindexer à n'importe quel moment

Une fois ces correctifs en place, `reindex` peut être lancé **à tout moment**, y compris pendant le `sync` : il
attend le verrou ou reprend son dernier morceau. Sans coupure : l'API lit l'ancien index derrière l'alias
jusqu'à la bascule atomique, l'ancien n'est supprimé qu'après.

Conditions restantes :

- **Disque** : ancien + nouvel index coexistent (≈ +30 Go pour JUDILIBRE ; poney a 341 Go libres après l'import).
- **Charge** : ES et Postgres sont chargés pendant 30–60 min ; recherches plus lentes → de préférence la nuit
  ou le week-end.
- *(Avant les correctifs de B1, il fallait lancer `reindex` hors de la fenêtre 23:45–00:15 ; ce n'est plus
  nécessaire.)*

Repartir de plus loin (reconstruire Postgres) :

| Source | Commande | Appelle l'API ? | Durée |
|---|---|---|---|
| LEGI, CASS, CAPP | `reimport [legi\|capp\|cass]` depuis les archives DILA conservées | non | non mesurée |
| JUDILIBRE, depuis les archives NDJSON.gz | `reimport judilibre` | non | non mesurée (pas encore exécuté sur poney ; 6,2 Go à relire) |
| JUDILIBRE, depuis l'API | `judilibre-full` | 2 628 appels mesurés | ≈ 1 h 37 mesurées + reconstruction ES |

Après un `reimport`, l'index du jeu concerné est reconstruit automatiquement (`update` de `SearchIndexer`).

## 11. Mode de service, statut et bascule

`JudilibreUpstream.get(path, query)` est le seul point par lequel les outils MCP lisent JUDILIBRE, et le proxy
REST passe par `JudilibreProxyController`. Introduire une interface :

```java
public interface JudilibreSource { JsonNode get(String path, Map<String, ?> query); }
```

- `LiveJudilibreSource` : l'actuel `JudilibreUpstream` (inchangé).
- `LocalJudilibreSource` : `/search`, `/decision`, `/taxonomy`, `/stats`, `/healthcheck` (Postgres + ES),
  renvoie le **même JSON** que l'API ; tout autre chemin → délégué au live.
- Le proxy REST utilise la même interface quand le backend n'est pas `live` (requêtes GET seulement).

### Le mode : `ALEX_MCP_JUDILIBRE_BACKEND`

| Valeur | Servi aux clients | En plus |
|---|---|---|
| `live` (défaut) | réponse de l'API JUDILIBRE, comme aujourd'hui | rien |
| `shadow` | toujours la réponse live | sur **100 % des requêtes**, comparaison **légère** en arrière-plan avec la copie locale : **ids seulement** (voir « Mode `shadow` » ci-dessous) |
| `local` | réponse locale (Postgres + ES) | repli sur le live si la dernière synchro date de plus de `ALEX_MCP_JUDILIBRE_MAX_STALENESS`, ou en cas d'erreur |

Réglages associés :

| Variable | Défaut | Rôle |
|---|---|---|
| `ALEX_MCP_JUDILIBRE_SHADOW_QUEUE` | 1000 | file des comparaisons en attente ; pleine → comparaison abandonnée et comptée, jamais d'attente côté utilisateur |
| `ALEX_MCP_JUDILIBRE_SHADOW_THREADS` | 2 | fils dédiés aux comparaisons |
| `ALEX_MCP_JUDILIBRE_MAX_STALENESS` | 48h | au-delà, `local` se replie sur le live |
| `ALEX_MCP_JUDILIBRE_INDEX` | false | construire et tenir à jour l'index ES JUDILIBRE (requis pour `shadow` et `local`) |

Le mode est un **réglage de configuration** (`/opt/alex/alex_mcp/.env`, puis `docker compose up -d api`), lu au
démarrage. Il n'est **pas modifiable par l'API** : ce serait un rôle administrateur, un état partagé et une
traçabilité à construire pour un réglage changé deux ou trois fois, sur un seul serveur. Il faut le déclarer
dans `application.yml` (`alex.alex_mcp.judilibre.backend: ${ALEX_MCP_JUDILIBRE_BACKEND:live}`, idem pour les autres réglages)
et dans l'`environment` du service `api` de `docker-compose.yml`, qui liste les variables une à une.

En revanche, le mode est **visible** :

- en-tête `X-Judilibre-Backend: live|shadow|local` sur toute réponse `/judilibre/**` (en `shadow`, la valeur
  est `live` puisque c'est la réponse live qui est servie ; en `local` avec repli, `live` aussi) ;
- même information dans le résultat des outils MCP JUDILIBRE (une ligne « Source : JUDILIBRE en direct /
  copie locale du <date> ») ;
- champ `backend` de la route de statut ci-dessous.

### Route de statut de la copie : `GET /judilibre-copie/status`

`/judilibre/stats` reste **le contrat JUDILIBRE** : en `live`, il renvoie les chiffres de JUDILIBRE, et on n'y
mélange pas l'état de notre copie. Cet état est exposé par une route **hors contrat**, qui lit **uniquement
Postgres** (aucun appel à PISTE) et fonctionne dans tous les modes. Le REST de l'API est public (seul `/mcp`
est protégé par défaut) : la route est **ajoutée explicitement** à `alex.alex_mcp.auth.protect` (`/mcp,/judilibre-copie`)
et exige donc un jeton Alex valide.

```json
{
  "ok": true,
  "alertes": [],
  "backend": "live",
  "copie": { "decisions": 2291087, "derniere_synchro": "2026-12-24T23:58:10Z",
             "pause": { "full": null, "delta": null } },
  "controle": { "date": "2026-12-21T02:00:00Z",
                "ecarts": [ { "jurisdiction": "tj", "year": 2026, "remote": 326704, "local": 326690 } ] },
  "quota_jour": { "calls": 2431, "bytes": 31457280, "rate_limit": [ "… dernier x-rate-limit …" ] },
  "import_complet": { "status": "DONE", "tranches": { "DONE": 152, "RUNNING": 0, "FAILED": 0 } },
  "index": { "present": false },
  "shadow": { "depuis": null, "jours": 0, "valide": false, "categories": {} }
}
```

Sources : `alex_mcp_judilibre.sync_state` (synchro, pause), dernier `checked_at` de `alex_mcp_judilibre.stats_snapshot` (contrôle, seules les
lignes en écart), `alex_mcp_judilibre.quota_usage` du jour, `alex_mcp_judilibre.slice` du dernier run, alias ES `<prefix>_judilibre` (`present`,
nombre de documents), `alex_mcp_judilibre.shadow_daily` (bloc `shadow` : agrégats et verdict des critères, voir
ci-dessous). Documentée dans `docs/MCP.md` / `DEPLOY.md`, pas dans `openapi/judilibre.json`.

**Alertes** : `ok` vaut `false` dès qu'une alerte est levée ; `alertes` en donne la liste :

| Alerte | Condition |
|---|---|
| `synchro_ancienne` | dernier delta réussi il y a plus de 36 h |
| `ecart_controle` | dernier contrôle `/stats` avec un écart hors tolérance non résolu au contrôle suivant |
| `tranche_failed` | une tranche de l'import complet en `FAILED` depuis plus de 24 h |
| `pause_longue` | une pause quota (full ou delta) active depuis plus de 24 h |
| `index_desynchronise` | index présent et nombre de documents ES ≠ Postgres de plus de 0,1 % |

Le même état alimente un indicateur de santé `judilibreCopie` dans `/healthz` (Spring Actuator, groupe
`liveness` exclu : une copie en retard ne doit pas faire redémarrer l'API), pour qu'une sonde externe puisse
s'y brancher.

### Mode `shadow` : 100 % du trafic, comparaison légère

But : mesurer, sur les vraies requêtes des utilisateurs, si la copie locale **trouverait les mêmes
décisions** que JUDILIBRE, sans jamais ralentir ni modifier la réponse servie. On ne compare **que des ids**
(et le `total`), jamais les textes, extraits ou surlignages.

**Ce qui est comparé, par point d'entrée :**

| Requête live | Calcul local (léger) | Mesures |
|---|---|---|
| `/search` | même requête traduite en ES, **`_source: false`**, sans surlignage, `size` = taille de la page live, `track_total_hits: true` ; plus une lecture par clé primaire des ids live (≤ 50) dans `alex_mcp_judilibre.decision` | recouvrement des ids de la page **parmi les ids live déjà présents en base locale**, même premier id, même `total` ; les ids live absents de la base sont comptés à part (`not_synced`) |
| `/decision?id=` | `SELECT update_date FROM alex_mcp_judilibre.decision WHERE id = ?` (clé primaire) | décision présente localement ou non |
| `/taxonomy`, `/stats`, `/healthcheck`, autres | non comparés (la complétude est déjà contrôlée par `/stats` chaque semaine, §9) | — |

**Pourquoi c'est léger :**

- la comparaison part **après** l'envoi de la réponse live, sur un pool dédié (`ALEX_MCP_JUDILIBRE_SHADOW_THREADS`)
  avec une file bornée (`ALEX_MCP_JUDILIBRE_SHADOW_QUEUE`) : file pleine → comparaison abandonnée et comptée
  (`dropped`), jamais d'attente ni d'erreur côté utilisateur ;
- côté ES, une requête sans `_source` ni surlignage ne lit que l'index inversé : quelques millisecondes ;
  côté Postgres, une lecture par clé primaire ;
- les ids live sont lus dans la réponse déjà reçue (pas de second appel à PISTE) : le mode `shadow` ne coûte
  **aucun quota** ;
- rien n'est écrit par requête : les résultats sont **agrégés en mémoire** puis ajoutés en base une fois par
  minute (une ligne par jour × catégorie) ;
- une erreur locale (ES indisponible, requête non traduisible) est comptée comme telle et n'affecte pas la réponse.

**Ne jamais fausser la mesure au détriment du local.** Une comparaison n'a de sens que si le live a donné une
réponse fiable **et** si l'écart est imputable à la copie locale. Chaque requête reçoit donc une **issue** ;
seule l'issue `compared` entre dans les recouvrements et les taux :

| Situation | Issue | Entre dans les critères ? |
|---|---|---|
| live en erreur : 5xx, timeout, réseau, 429 / quota, réponse illisible | `live_error` ; et si le local a répondu : `live_error_local_ok` (information de disponibilité) | **non** : aucun ids live à comparer ; ni écart, ni succès |
| live refuse la requête (400, paramètre invalide) | `live_rejected` | non |
| copie locale en retard : dernière synchro > `ALEX_MCP_JUDILIBRE_MAX_STALENESS` | `local_stale` | non : on mesurerait la synchro, pas la recherche (l'alerte vient de la route de statut) |
| `/decision` absente en local, mais `update_date` live postérieure à la dernière synchro | `pending_sync` | non : publiée depuis la dernière nuit, elle arrivera au prochain passage |
| `/search` : ids live absents de la base locale | `not_synced` (compté par id) | exclus du recouvrement ; suivis par leur propre critère (complétude, voir ci-dessous) |
| erreur locale (ES, traduction) avec live correct | `local_error` | **oui**, contre le local : c'est un vrai défaut |
| file pleine | `dropped` | non, mais plafonné (≤ 1 %) |
| live et local corrects | `compared` | oui |

Ainsi une panne ou une lenteur de JUDILIBRE fait **baisser le nombre de comparaisons**, jamais le score du
local ; le seul effet visible est un échantillon plus long à réunir (la catégorie reste « non mesurée » plus
longtemps).

Inversement, `live_error_local_ok` ne **compte pas en faveur** du local dans les critères : c'est un
indicateur de disponibilité affiché à côté, pas un succès de parité. En `shadow`, une erreur live reste une
erreur pour l'utilisateur : on ne sert jamais le local dans ce mode.

**Catégories** (déduites des paramètres, pour juger chaque usage séparément) : `numero` (la requête ressemble à
un numéro de pourvoi / RG), `visa` (`field=visa`, outil `judilibre_citant_article`), `filtres` (sans `query`),
`texte` (le reste), `decision`.

**Stockage** (migration `V6__judilibre_shadow.sql`, phase B3 ; V5 est `search_rebuild`) :

```sql
CREATE TABLE alex_mcp_judilibre.shadow_daily (              -- agrégats, upsert chaque minute
    day            date    NOT NULL,
    translation_version integer NOT NULL,          -- version de la traduction /search (constante du code, +1 à chaque correction)
    category       text    NOT NULL,               -- numero / visa / filtres / texte / decision
    requests       integer NOT NULL DEFAULT 0,     -- requêtes live vues
    compared       integer NOT NULL DEFAULT 0,     -- issue compared : seule base des taux ci-dessous
    dropped        integer NOT NULL DEFAULT 0,     -- abandonnées (file pleine)
    live_errors    integer NOT NULL DEFAULT 0,     -- exclues : live en erreur
    live_errors_local_ok integer NOT NULL DEFAULT 0, --   … dont le local a répondu (disponibilité, informatif)
    live_rejected  integer NOT NULL DEFAULT 0,     -- exclues : 400 du live
    local_stale    integer NOT NULL DEFAULT 0,     -- exclues : copie locale en retard
    pending_sync   integer NOT NULL DEFAULT 0,     -- exclues : décision publiée depuis la dernière synchro
    live_ids       integer NOT NULL DEFAULT 0,     -- /search : ids live vus (requêtes compared)
    not_synced     integer NOT NULL DEFAULT 0,     -- /search : ids live absents de la base locale
    local_errors   integer NOT NULL DEFAULT 0,     -- compte contre le local
    overlap_sum    double precision NOT NULL DEFAULT 0, -- somme des recouvrements (0..1), moyenne = overlap_sum / compared
    first_equal    integer NOT NULL DEFAULT 0,     -- même premier id
    total_equal    integer NOT NULL DEFAULT 0,     -- même total
    found          integer NOT NULL DEFAULT 0,     -- decision : présente localement
    PRIMARY KEY (day, translation_version, category)
);

CREATE TABLE alex_mcp_judilibre.shadow_miss (               -- les pires écarts, pour ajuster la traduction /search
    at             timestamptz NOT NULL,
    category       text        NOT NULL,
    params         jsonb       NOT NULL,            -- paramètres de la requête (pas de réponse, pas de texte)
    live_ids       text[]      NOT NULL,
    local_ids      text[]      NOT NULL,
    overlap        double precision NOT NULL
);                                                 -- au plus 1000 lignes (les plus récentes), purge > 30 jours
```

`shadow_miss` ne garde que les requêtes dont le recouvrement est < 0,5 (ou une décision absente) ; c'est le
matériau pour corriger la traduction `/search` (§6).

Les agrégats en mémoire sont aussi écrits à l'**arrêt** de l'API (hook d'arrêt Spring), pour ne pas perdre la
dernière minute à chaque déploiement.

**Écart validé : critères de passage en `local`**, calculés sur **toutes les mesures de la version de
traduction courante** (`translation_version` la plus récente, depuis sa mise en production ; les mesures d'une
version précédente ne comptent pas), sans durée minimale ni fenêtre glissante : le trafic est faible, et c'est
le nombre de comparaisons, pas le temps passé, qui rend la mesure significative. Affichés par la route de
statut (`shadow.valide`) :

| Catégorie | Critère | Échantillon minimal |
|---|---|---|
| `decision` | présente localement ≥ 99,9 % des `compared` (les décisions publiées depuis la dernière synchro sont déjà exclues, `pending_sync`) | 200 |
| `numero` | même premier id ≥ 99 % | 50 |
| `filtres` | même `total` ≥ 99 % | 100 |
| `visa` | recouvrement moyen ≥ 0,8 | 50 |
| `texte` | recouvrement moyen ≥ 0,7 | 200 |
| recherches | complétude : `not_synced` ≤ 0,5 % des `live_ids` | — |
| toutes | `dropped` ≤ 1 % des requêtes vues, `local_errors` ≤ 0,1 % des `compared` + `local_errors` | — |

Tous les taux ont pour dénominateur les requêtes `compared` (ou les ids qu'elles contiennent), **jamais** les
requêtes vues : les issues exclues ne peuvent ni dégrader ni améliorer un critère. Le bloc `shadow` de la
route de statut affiche toutefois les compteurs d'exclusion (`live_errors`, `local_stale`…), pour voir
pourquoi un échantillon tarde à se constituer.

Réalisation (B3) : `même total` s'entend à 0,1 % près (la copie a jusqu'à un jour de retard) ; une recherche
dont aucun id live n'est encore dans la copie ne compte que pour la complétude (`not_synced`), pas comme
comparaison ; `shadow_miss` garde aussi la version de traduction.

Une catégorie sous son échantillon minimal est « non mesurée » : elle ne bloque pas la validation si elle
n'est pas utilisée en pratique, mais la route de statut le signale. Exception : **`decision` et `texte` doivent
être mesurées** (échantillon minimal atteint) pour que `shadow.valide` soit vrai ; sans cela, l'absence de
trafic suffirait à « valider » le local. Tant que ce n'est pas le cas, le statut affiche `shadow.valide = null`
(non mesuré) et le nombre de comparaisons manquantes. Le passage en `local` reste un **réglage
de configuration** décidé par un humain quand `shadow.valide = true`.

### Tant que poney est le seul serveur

API, Postgres, ES, importeur, PianoML et l'OCR partagent la même machine, et la mémoire est la contrainte
principale (§7). D'où l'ordre suivant :

1. **En mode `live`** : la copie Postgres, la synchro quotidienne, les contrôles `/stats`, la route de statut
   (19 Go de disque mesurés + 6,2 Go d'archives, presque pas de mémoire). La copie est complète et suivie, mais pas encore servie.
2. **Pas d'index ES JUDILIBRE** tant qu'on ne passe pas en `shadow` : 25–30 Go et de la mémoire pour un index
   que personne n'interroge. Attention : `SearchIndexer.update()` reconstruit **automatiquement** tout index
   dont l'alias manque ; il faut donc un réglage explicite, `ALEX_MCP_JUDILIBRE_INDEX` (défaut `false`) : à `false`,
   `SearchIndexer` ignore le type JUDILIBRE et la synchro n'alimente pas l'outbox (kind `judilibre`) ; passé à
   `true`, le `sync` suivant (ou `reindex`) construit l'index depuis Postgres en 30–60 min, puis l'outbox prend
   le relais. L'API refuse de démarrer en `shadow` ou `local` si `ALEX_MCP_JUDILIBRE_INDEX=false`.
3. **`shadow` sur 100 % du trafic**, comparaison légère (ids), puis **`local`** quand `shadow.valide = true`.

## 12. Décisions ouvertes

Aucune n'est un préalable aux phases du plan : chacune a une valeur par défaut, appliquée tant qu'elle n'est pas tranchée.

1. **Application PISTE dédiée** à l'import, pour séparer son quota de celui des utilisateurs MCP. Par défaut :
   identifiants du proxy, avec le débit, le budget et la réserve du §4.
2. **Mémoire** d'ES sur poney, à arbitrer avec PianoML et l'OCR. Par défaut : la règle de la phase B2 du plan
   (heap fixé d'après la mémoire disponible mesurée). Le disque, lui, est réglé : 341 Go libres et 18 %
   d'occupation mesurés après l'import (≈ 25 % avec l'index ES), seuil ES atteint dans 6 à 10 ans.
3. Garder ou retirer les jeux DILA **CASS / CAPP** une fois JUDILIBRE en place.
4. Reproduire localement `/export`, `/scan`, `/transactionalhistory` (utile seulement si des tiers consomment
   notre API comme source de synchronisation) — non prévu en v1.
5. Télécharger les **pièces jointes** (`files`, PDF de rapports et avis) ou garder les liens — liens en v1.
