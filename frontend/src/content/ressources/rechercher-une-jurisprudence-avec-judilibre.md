---
title: "Rechercher une jurisprudence avec Judilibre"
slug: rechercher-une-jurisprudence-avec-judilibre
description: "Les vingt paramètres de recherche de l'API officielle, la taxonomie des filtres, le texte d'une décision et la zone « textes appliqués » : la mécanique, exemple à l'appui."
categorie: Guide
date: 2026-12-05
lecture: 7 min
auteur: e-actes
---

L'API JUDILIBRE de la Cour de cassation n'expose pas une boîte de recherche : elle expose des filtres. Les
connaître change le résultat. Le service relaie cette API — avec ses propres credentials, un cache de sept jours, et
les mêmes paramètres — et importe en plus les archives ouvertes CASS et CAPP.

## La recherche, paramètre par paramètre

```bash
curl 'https://api.legi.e-actes.app/judilibre/search?query=responsabilit%C3%A9%20du%20fait%20des%20choses&jurisdiction=cc&chamber=civ2&sort=date&order=desc&page_size=10'
```

| Paramètre | Usage |
|---|---|
| `query` | Termes recherchés. Sans `field`, la zone courante est utilisée. |
| `field` | Zone ciblée : texte, sommaire, solution, numéro de pourvoi… |
| `operator` | `et` / `ou` entre les termes de `query`. |
| `type` | Type de décision. |
| `theme` | Thèmes du plan de classification. |
| `chamber` | Chambre — les valeurs exactes viennent de la taxonomie. |
| `formation` | Formation de jugement. |
| `jurisdiction` | Ordre ou juridiction. |
| `location` | Lieu (cour d'appel, ville). |
| `publication` | Niveau de publication (bulletin, site…). |
| `solution` | Rejet, cassation, non-admission… |
| `date_start` / `date_end` | Bornes de la date de décision, en `AAAA-MM-JJ`. |
| `sort` / `order` | Champ de tri et sens. `sort=date&order=desc` pour la veille. |
| `page` / `page_size` | Pagination. |
| `resolve_references` | Développe les références de textes visées — c'est ce qui permet de chaîner droit écrit et jurisprudence. |
| `withFileOfType` | Filtre sur la nature des documents rattachés. |
| `particularInterest` | Décisions signalées comme présentant un intérêt particulier. |

Un piège fréquent : les valeurs de filtre ne sont pas du texte libre. `chamber=civ2` fonctionne,
`chamber=2ème chambre civile` non. D'où l'opération de taxonomie.

## Demander les valeurs possibles

```bash
curl 'https://api.legi.e-actes.app/judilibre/taxonomy?id=chamber'
```

La réponse donne les valeurs admises pour le champ — `solution`, `formation`, `publication`, `location`
suivent la même logique. C'est l'appel à faire une fois, au démarrage de votre client, plutôt que de deviner.

## Le texte d'une décision

Chaque résultat porte un identifiant JUDILIBRE — une chaîne opaque, à ne pas confondre avec les
`JURITEXT…` des fonds importés CASS et CAPP. Le texte pseudonymisé complet se reprend directement :

```bash
curl 'https://api.legi.e-actes.app/judilibre/decision?id=6b131eda6c2e177812957073'
```

On y trouve le corps de la décision, le sommaire lorsque la Cour le publie, la date, la chambre, la formation,
la solution, le numéro de pourvoi, et les métadonnées de procédure. Les noms des parties sont retirés à la
source : le service ne réidentifie personne, et les journaux du serveur n'enregistrent pas les questions posées.

## Le chaînon qui manque d'habitude : les textes appliqués

La question n'est presque jamais « quelles décisions mentionnent tel mot ». Elle est : *« qu'a fait le juge de
l'article sur lequel je m'appuie ? »* Deux chemins :

1. la zone **textes appliqués** de la recherche, qui rattache une décision aux visas et aux visas d'annulation ;
2. l'outil MCP `judilibre_citant_article`, qui prend un article (`LEGIARTI…`) et rend les décisions qui le
   visent, les plus récentes d'abord.

Inversement, `resolve_references=true` sur une recherche donne les articles visés par les résultats : de la
jurisprudence au texte, et du texte à la jurisprudence, la boucle est fermée sans sortir de l'API.

## Ce qui est importé chez nous, en plus

L'import des archives ouvertes ajoute deux fonds consultables sans dépendre du quota de l'API officielle :

- **CASS** — Cour de cassation ;
- **CAPP** — cours d'appel, par cour.

Les décisions sont indexées dans Elasticsearch (titre, juridiction, solution, sommaire, contenu) avec un
analyseur adapté au français : élisions, accents ignorés, formes fléchies rapprochées, et des sous-champs
`.exact` pour les tris et les facettes. À ce jour, les deux fonds portent 219 804 décisions.

Une précision technique qui a son importance si vous chargez les deux : quelques identifiants `JURITEXT`
existent deux fois (13 sur 219 804 dans le relevé du 20 décembre 2026), la même décision étant publiée au
global et dans sa branche de chambre. Documents et index sont donc clés `fond:texte_dir:id`.

## Trois recherches utiles, prêtes à adapter

- **Vigilance sur un texte** : `judilibre_citant_article` sur l'article suivi, puis comparaison avec la liste de
  la semaine précédente.
- **Position d'une chambre** : `chamber=…&solution=cassation&date_start=…` pour mesurer ce qui casse, là où
  `solution=rejet` montre ce qui tient.
- **Arrêts de principe** : `publication=…&particularInterest=true`, tri par date.

## Honnêteté sur la couverture

JUDILIBRE publie ce que la Cour et les cours d'appel décident de publier. Une décision non publiée, effacée,
ou publiée avec une pseudonymisation différente n'apparaît pas ici — ou plus. Si une décision que vous attendez
est absente, la première question à poser est : « est-elle publiée à la source ? » La seconde, pour nous :
`support@e-actes.app`.
