# Outils MCP BODACC — conception

Statut : **en cours** (1er janvier 2027). Option A (proxy de l'API en direct) retenue ; implémentés : `bodacc_rechercher`, `bodacc_annonce`, `bodacc_entreprise`, `bodacc_procedures_collectives`, `bodacc_retablissement_personnel`, `bodacc_referentiel` (paquet `fr.alex_app.mcp.bodacc`, un outil par classe dans `fr.alex_app.mcp.mcp.bodacc`, assemblés par `BodaccTools`).

## 1. La source : l'API BODACC (OpenDataSoft, DILA)

| | |
|---|---|
| Base | `https://bodacc-datadila.opendatasoft.com/api/explore/v2.1/catalog/datasets/annonces-commerciales` |
| Authentification | aucune (Licence Ouverte) |
| Volume | ≈ 52 millions d'annonces (BODACC A, B et C) |
| Quota | en-têtes `X-RateLimit-*` : 7 000 000 requêtes par jour pour tout le domaine, remis à zéro à minuit UTC ; réponses en cache 60 s |
| Pagination | `limit` ≤ 100, **`offset + limit` ≤ 10 000** ; au-delà, passer par `/exports/json|csv` (sans limite) ou découper par dates |
| Langage | ODSQL : `where`, `select`, `group_by`, `order_by`, `search()`, `like`, `date'2026-12-01'` |
| Autres points d'accès | `/records`, `/facets`, `/exports/{json,csv,…}` ; jeux annexes `ac_mapping_famille_avis`, `ac_mapping_type_avis`, `glossaire` |
| Fichiers bruts | XML DILA : `https://echanges.dila.gouv.fr/OPENDATA/BODACC/` (`FluxAnneeCourante/`, `FluxHistorique/`, `Modele/` XSD, `Documentation/`) |

### Champs utiles

- Identification : `id` (`A202602384036` = publication + parution + numéro), `publicationavis` (A, B, C),
  `parution`, `dateparution`, `numeroannonce`, `url_complete` (fiche bodacc.fr).
- Classement : `typeavis` (`annonce`, `rectificatif`, `annulation`), `familleavis` (voir ci-dessous).
- Localisation : `numerodepartement`, `departement_nom_officiel`, `region_*`, `ville`, `cp`, `tribunal`.
- Personne : `commercant` (nom affiché), `registre` (SIREN, **à plusieurs valeurs** : `832072581` et
  `832 072 581` ; un filtre `registre="832072581"` fonctionne).
- **Champs JSON sérialisés en texte** (à décoder côté serveur) : `listepersonnes`, `listeetablissements`,
  `jugement` (`type`, `famille`, `nature`, `date`, `complementJugement`), `acte`, `modificationsgenerales`,
  `radiationaurcs`, `depot`, `listeprecedentexploitant`, `listeprecedentproprietaire`, `divers`,
  `parutionavisprecedent` (pour relier un rectificatif à l'avis d'origine).

### Familles d'avis (`familleavis`, volumes au 1er janvier 2027)

| Code | Libellé | Annonces |
|---|---|---|
| `dpc` | Dépôts des comptes (BODACC C) | 27,0 M |
| `modification` | Modifications diverses | 8,7 M |
| `creation` | Créations | 6,8 M |
| `radiation` | Radiations | 4,4 M |
| `collective` | Procédures collectives | 3,4 M |
| `vente` | Ventes et cessions | 0,9 M |
| `immatriculation` | Immatriculations | 0,7 M |
| `divers` | Annonces diverses | 4 962 |
| `conciliation` | Procédures de conciliation | 4 387 |
| `retablissement_professionnel` | Rétablissement professionnel (C. com. L.645-1) | 1 321 |
| `cbc` | Rapports relatifs à l'impôt sur les bénéfices | 122 |

### Le rétablissement personnel dans les données : ce qu'on trouve

Il n'existe **pas de famille « rétablissement personnel »**. Ce que l'on trouve :

1. **Le rétablissement personnel (surendettement, C. consom.)** : ces annonces sont rangées dans `collective`,
   avec la nature `Autre jugement et ordonnance`. On ne les distingue que par le texte de
   `jugement.complementJugement`, par exemple « Prononce le rétablissement personnel sans LJ », « Prononce la
   clôture du rétablissement personnel avec LJ pour insuffisance d'actif ». Elles viennent des greffes de
   tribunaux judiciaires. **Volume très faible** : 25 à 37 annonces selon la requête
   (`like` ou `search(jugement, …)`). La couverture de l'open data paraît donc partielle : il faut le
   vérifier dans la documentation DILA avant d'y promettre l'exhaustivité.
2. **Le surendettement du patrimoine personnel d'un entrepreneur individuel** (régime de l'EI depuis 2022) :
   « Constate l'état de surendettement du patrimoine personnel et renvoie devant la commission de
   surendettement », « Jugement déclarant recevable … renvoyant à la commission ». On en compte environ 130.
3. **Le rétablissement professionnel** (famille dédiée, 1 321 annonces) : c'est une autre procédure, mais
   elle est souvent confondue avec le rétablissement personnel et lui est voisine en pratique.

Conséquence : pour isoler ces annonces, l'outil doit **chercher dans le texte, puis classer le résultat**
(expressions régulières sur `complementJugement`). Un simple filtre sur la famille ne suffit pas.

## 2. Outils proposés

Ils suivent les conventions de `docs/MCP.md` : noms en français, préfixe `bodacc_`, réponses en texte
français mis en forme pour un assistant, curseur `debut` pour paginer, et une erreur lisible qui indique
quel outil utiliser à la place.

### 2.1 `bodacc_rechercher` — la recherche générale

| Paramètre | Type | Traduction ODSQL |
|---|---|---|
| `texte` | chaîne | `search("…")` (plein texte, approché) |
| `expression_exacte` | booléen | passe de `search()` à `like "…"` (expression exacte) |
| `famille` | énumération ou liste | `familleavis in (…)` |
| `type_avis` | `annonce` \| `rectificatif` \| `annulation` | `typeavis=…` |
| `bulletin` | `A` \| `B` \| `C` | `publicationavis=…` |
| `siren` | 9 chiffres | `registre="…"` (espaces retirés) |
| `nom` | chaîne | `search(commercant, …) or search(listepersonnes, …)` |
| `departement`, `code_postal`, `ville`, `tribunal` | chaînes | égalité ou `like` |
| `date_min`, `date_max` | AAAA-MM-JJ | `dateparution >= date'…'` |
| `tri` | `recent` (par défaut) \| `ancien` | `order_by=dateparution desc, id` |
| `limite` (≤ 50), `debut` | | voir la section 3.3 |

La réponse est une liste compacte : date, bulletin, famille, nature du jugement, dénomination ou nom,
SIREN, ville, tribunal, `id`, lien bodacc.fr. Elle annonce le total exact (`total_count`) et comment
obtenir la suite.

### 2.2 `bodacc_annonce` — une annonce complète

- Entrée : `id` (`A202602384036`), ou l'URL bodacc.fr.
- Sortie : tous les blocs JSON décodés et rédigés en clair (personne, établissements, jugement, acte,
  modifications, dépôt, précédents exploitant et propriétaire), le lien vers le PDF et le lien vers l'avis
  précédent quand c'est un rectificatif ou une annulation.

### 2.3 `bodacc_entreprise` — l'historique d'une entreprise

- Entrée : `siren`, ou `nom` avec `departement` pour lever l'ambiguïté.
- Sortie : la **chronologie** de toutes les annonces, regroupées par famille. Une synthèse vient en tête :
  date d'immatriculation, dernières modifications, dernier dépôt des comptes, **procédure collective en
  cours** (dernière nature de jugement, mandataire ou liquidateur s'il est cité), radiation.
- C'est l'outil de « due diligence ». Il complète naturellement une recherche Judilibre.

### 2.4 `bodacc_procedures_collectives` — le contentieux des entreprises en difficulté

- Filtres : `nature` (énumération normalisée : `ouverture_sauvegarde`, `ouverture_rj`, `ouverture_lj`,
  `conversion_lj`, `plan_redressement`, `plan_cession`, `resolution_plan`, `cloture_insuffisance_actif`,
  `cloture_extinction_passif`, `etat_creances`, `faillite_personnelle`, `interdiction_gerer`, `autre`),
  plus `departement`, `tribunal`, `date_min`, `date_max`, `siren`.
- Sur `jugement`, la nature est une chaîne libre : le serveur garde une **table de correspondance** entre
  chaque valeur normalisée et les libellés DILA observés (une quinzaine en décembre 2026). Il filtre avec
  `jugement like "…"` et vérifie ensuite le résultat après décodage.
- La sortie ajoute la date du jugement, la date de cessation des paiements et le mandataire quand ils
  figurent dans le texte.

### 2.5 `bodacc_retablissement_personnel` — l'outil prioritaire

- Filtres : `categorie` (liste), `departement`, `tribunal`, `date_min`, `date_max`, `nom`,
  `inclure_professionnel` (booléen).
- Les catégories sont obtenues en classant `complementJugement` par expressions régulières :

| Catégorie | Motifs (insensibles à la casse et aux accents) |
|---|---|
| `rp_sans_lj` | `rétablissement personnel sans (LJ\|liquidation)` |
| `rp_avec_lj_ouverture` | `ouvr\w* .*rétablissement personnel avec (LJ\|liquidation)` |
| `rp_avec_lj_cloture` | `clôture .*rétablissement personnel` |
| `surendettement_patrimoine_personnel` | `surendettement du patrimoine personnel`, `renvo\w* .*commission de surendettement` |
| `retablissement_professionnel` | `familleavis="retablissement_professionnel"` (ouverture, clôture, conversion) |
| `autre_rp` | contient « rétablissement personnel » mais n'entre dans aucune des catégories ci-dessus |

- Stratégie de requête : réunir `search(jugement,"rétablissement personnel")`,
  `jugement like "surendettement"` et, si demandé, `familleavis="retablissement_professionnel"`. Les volumes
  étant faibles, **tout charger par export**, puis classer, dédoublonner et trier en mémoire.
- La sortie donne, pour chaque annonce : la date du jugement, le n° RG quand il est extrait
  (`N° RG : 26/01019`), le tribunal, le débiteur, la catégorie, le lien bodacc.fr. Elle rappelle que la
  couverture de l'open data est partielle (voir 1.).

### 2.6 `bodacc_statistiques` — les tendances

- Entrées : `famille` ou `nature`, `grouper_par` (`mois`, `annee`, `departement`, `region`, `tribunal`,
  `famille`), des filtres de période et de lieu.
- Calcul : ODSQL `select=…, count(*) as n&group_by=…`, côté serveur OpenDataSoft, donc aucun volume à
  rapatrier. Exemple : le nombre d'ouvertures de liquidation judiciaire par mois dans le Var en 2026.

### 2.7 `bodacc_veille` — les nouveautés depuis une date

- Entrées : `depuis` (date), et une liste de `siren` **ou** des critères au format de `bodacc_rechercher`.
- Sortie : les annonces parues depuis cette date, avec l'indication « nouvelle procédure collective »,
  « radiation », etc. L'outil ne garde aucun état : la persistance des listes de surveillance ou l'envoi
  d'alertes relève d'une étape ultérieure (voir la section 4).

### 2.8 `bodacc_referentiel` — les valeurs possibles et le glossaire

- `quoi` : `familles`, `types_avis`, `natures_jugement`, `categories_rp`, `departements`, `glossaire`
  (avec `terme` facultatif).
- Sources : les jeux `ac_mapping_*` et `glossaire`, ainsi que la table de correspondance de la section 2.4.
  C'est l'équivalent de `judilibre_taxonomie`.

Ordre de priorité proposé : **2.5, 2.1, 2.2, 2.3**, puis 2.4, 2.8, 2.6 et 2.7.

## 3. Architecture

### 3.1 Option A (recommandée d'abord) : un client de l'API en direct

Un paquet `fr.alex_app.mcp.bodacc` dans le backend Spring, sur le modèle du proxy Judilibre :

- `BodaccClient` : `RestClient` vers OpenDataSoft, construction ODSQL **par liste blanche** (jamais de
  concaténation brute de texte utilisateur : échapper `"` et `\`, valider le SIREN, les dates et les
  énumérations), délai de réponse et nouvelle tentative sur 429 et 5xx.
- `BodaccDecoder` : décode les champs JSON et en fait des objets `Annonce`, `Jugement`, `Personne`, etc.
- `BodaccClassifier` : les natures normalisées de 2.4 et les catégories RP de 2.5 (tests unitaires sur
  des annonces réelles enregistrées, comme `tools/piste`).
- `BodaccFormatter` : le texte français renvoyé aux assistants.
- Cache Caffeine de 5 à 15 min par requête normalisée (le BODACC paraît une fois par jour ouvré).
- Facultatif : un proxy REST `/bodacc/**` visible dans le Swagger UI, comme `/judilibre`.

Avantages : données fraîches, aucun stockage, livrable en quelques jours. Limites : recherche plein texte
approchée (`search()` trouve « personnel » seul), curseur plafonné à 10 000, dépendance à un service tiers.

### 3.2 Option B (plus tard) : un import local

L'importeur existant est étendu aux flux XML DILA (`FluxHistorique`, puis `FluxAnneeCourante` chaque
nuit), vers Postgres et Elasticsearch, comme pour LEGI. Cela apporte : l'analyse française et les
expressions exactes, le classement RP **calculé à l'import** et indexé, l'absence de plafond de
pagination, des jointures avec Judilibre et Légifrance. C'est à envisager si les volumes (52 M d'annonces,
surtout des dépôts de comptes) ou les besoins de veille le justifient. On peut n'importer que A et B.

### 3.3 Pagination au-delà de 10 000

Le curseur `debut` est opaque. Il code `(dateparution, id)` de la dernière ligne, et la page suivante
ajoute `where (dateparution < d) or (dateparution = d and id < i)`. On évite ainsi `offset` et son plafond.

## 4. Données personnelles et précautions

- Les annonces RP et surendettement concernent des **particuliers** (nom, adresse personnelle). Outils
  réservés aux comptes authentifiés (c'est déjà le cas avec le DPoP de `/mcp`). Aucune page publique
  indexable.
- Journaux : enregistrer `sub` et le nom de l'outil, **jamais** les noms recherchés.
- Pas de mise en cache durable des réponses nominatives. Signaler dans chaque réponse RP la date de
  parution, pour que l'assistant n'en tire pas de conclusion sur une situation actuelle.
- Vérifier les conditions de réutilisation DILA du BODACC (PDF `DILA_API-BODACC_Presentation_*.pdf`) et la
  doctrine CNIL sur la réutilisation de données de publicité légale, avant toute veille nominative ou tout
  stockage (option B, `bodacc_veille` avec état).

## 5. Étapes

1. `BodaccClient`, `BodaccDecoder` et `bodacc_annonce`, tests sur des réponses enregistrées.
2. `bodacc_retablissement_personnel` et son classificateur (jeu d'essai : les ~37 + ~130 annonces actuelles).
3. `bodacc_rechercher` et `bodacc_entreprise`.
4. `bodacc_procedures_collectives`, `bodacc_referentiel`, `bodacc_statistiques`.
5. Mise à jour de `docs/MCP.md` (tableau des outils, carte `GET /mcp`), test de bout en bout.
6. Décider de l'option B au vu de l'usage.

## 6. Bac à sable du plugin : `masquer_personnes`

Paramètre réservé au plugin alex-app.fr (ajouté par ses hooks Claude Code et son plugin OpenCode, invisible pour le
modèle) : pour une annonce qui concerne une personne physique, noms entourés de `⟦P:…⟧`, identifiant de
`⟦ID:…⟧`, URL et avis précédent retirés, adresses réduites à la ville, SIREN, répertoire des métiers, codes postaux et
n° RG masqués, y compris dans les textes libres (`fr.alex_app.mcp.bodacc.Masquage`). Le plugin remplace ensuite les
marques par les jetons de la copie anonymisée. Les annonces des personnes morales sont rendues telles quelles.
