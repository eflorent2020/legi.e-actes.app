---
title: "Le fond Cour de cassation est importé"
slug: import-du-fond-cass
description: "CASS rejoint CAPP dans la base : les décisions de la Cour de cassation sont consultables sans dépendre du quota de l'API officielle. Volumétrie, index, ce que ça change."
categorie: Actualité
date: 2026-12-15
lecture: 3 min
auteur: e-actes
---

Les archives ouvertes de la Cour de cassation sont maintenant importées et indexées. Le service sert donc deux
fonds de jurisprudence judiciaire en local — **CAPP** (cours d'appel) et **CASS** (Cour de cassation) — en plus
du relais en direct de l'API JUDILIBRE.

## Les chiffres

Dump complet de 264 Mo pour CASS, 292 Mo pour CAPP. Les deux fonds réunis portent **219 804 décisions**, chacune
avec son texte pseudonymisé, son sommaire quand il existe, sa juridiction, sa date, sa formation, sa solution et
ses liens vers les textes visés.

L'import suit le même pipeline que la Légifrance : les archives `.tar.gz` sont lues à la volée, sans être
désarchivées, converties en lignes par des threads parallèles, écrites en bloc dans PostgreSQL, puis indexées
dans Elasticsearch depuis la base — jamais depuis le XML.

## Ce que l'import a révélé

Un même identifiant `JURITEXT` peut être publié deux fois : la même décision figure au global et dans sa branche
de chambre, en deux éditions distinctes. Mesuré sur le relevé du 20 décembre 2026 : **13 identifiants sur
219 804**. Conséquence technique — les documents de recherche et la file d'indexation sont désormais clés
`fond:texte_dir:id`, pas seulement `id`. Un `id` seul ne désigne pas toujours un document.

Autre point de structure : une décision est un document à version unique. Pas de chronologie, pas de STRUCTURE,
pas de liste de versions : le modèle LEGI des textes et des articles ne lui convient pas. Elle a donc ses
tables (`decision`, `decision_lien`), son index (`legi_decisions`) et sa propre chronologie d'import.

## Un plein qui ne touche pas l'autre

Réimporter complètement CASS efface les lignes du fonds `cass` et d'elles seules. Les cours d'appel, les textes
législatifs, les articles : rien ne bouge. Chaque dataset garde sa chronologie d'archives, et un lot `FAILED`
est rejoué sans bloquer les autres fonds.

## Ce que ça change pour vous

- **Recherche locale.** Les décisions ne dépendent plus du quota ni de la disponibilité de l'API officielle pour
  être trouvées ; JUDILIBRE reste la source du texte à jour, avec son cache de sept jours.
- **Chaînage.** Les liens `decision_lien` relient une décision aux textes qu'elle vise — le chemin
  « article → décisions qui l'appliquent » et « décision → textes appliqués » est dans la base.
- **Compatibilité.** Les opérations REST et les outils MCP gardent le contrat JUDILIBRE : mêmes noms de
  paramètres, mêmes valeurs de taxonomie.

## Ce qui vient

La recherche plein-texte côté Légifrance (opération `/search` du contrat), les comptes et les clés API, puis
les alertes de nouvelle version. L’état exact, corpus par corpus, est tenu sur la page Sources juridiques.
