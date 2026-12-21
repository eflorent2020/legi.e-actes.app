---
title: "Connecter un assistant IA au droit français"
slug: connecter-un-assistant-ia-au-droit-francais
description: "Claude Code, Cursor, Cline ou votre propre agent : trois lignes de configuration pour qu'ils répondent sur les codes et la jurisprudence avec l'identifiant et la date du texte."
categorie: Guide
date: 2026-12-18
lecture: 6 min
auteur: e-actes
---

Un assistant qui répond sur le droit sans lire la source invente des articles. Le brancher sur le service, c'est
lui donner sept outils qui interrogent les textes consolidés de la Direction de l'information légale et
administrative (DILA) et les décisions de la Cour de
cassation, et qui répondent en français avec l'identifiant, la date et la chambre.

## Ce dont vous avez besoin

Une URL, et rien d'autre. Le serveur MCP est public : pas de jeton, pas d'en-tête d'authentification, pas de
compte.

```json
{
  "mcpServers": {
    "mcp-e-actes": {
      "type": "http",
      "url": "https://mcp.e-actes.app/mcp"
    }
  }
}
```

Sous Claude Code, la même chose tient en une ligne :

```bash
claude mcp add --transport http mcp-e-actes https://mcp.e-actes.app/mcp
```

Dans Cursor, Cline, ou n'importe quel client « streamable HTTP », collez le bloc ci-dessus dans le fichier de
configuration des serveurs. Le transport est JSON-RPC 2.0 sur `POST`, sans session.

## Les sept outils

| Outil | Ce qu'il fait | État |
|---|---|---|
| `legifrance_consulter` | Texte complet d'un document par son identifiant (`LEGIARTI…`, `LEGISCTA…`, `LEGITEXT…`), avec `version` à une date et `debut` pour reprendre la lecture | servi |
| `judilibre_rechercher` | Recherche de décisions, filtres officiels : chambre, formation, solution, dates, publication, zone | servi |
| `judilibre_decision` | Texte pseudonymisé intégral d'une décision par son identifiant | servi |
| `judilibre_citant_article` | Décisions qui visent un article donné, les plus récentes d'abord | servi |
| `jurisprudence_question` | Sur une question : décisions publiées les plus pertinentes **et** les plus récentes, dédupliquées | servi |
| `judilibre_taxonomie` | Valeurs possibles d'un filtre (`chamber`, `solution`, `location`…) | servi |
| `legifrance_rechercher` | Recherche plein-texte Légifrance | 501 tant que `/search` n'est pas servi |

Le dernier point est volontaire. Une opération non implémentée répond `501 Not Implemented` avec, dans le
message, l'outil à utiliser à la place — jamais un `200` vide que l'assistant interpréterait comme « il n'existe
rien ».

## Un aller simple, en trois appels

Vérifier que le serveur répond, lister les outils, poser une question :

```bash
curl -sS -X POST https://mcp.e-actes.app/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize",
       "params":{"protocolVersion":"2025-06-18"}}'

curl -sS -X POST https://mcp.e-actes.app/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'

curl -sS -X POST https://mcp.e-actes.app/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call",
       "params":{"name":"legifrance_consulter",
                 "arguments":{"id":"LEGIARTI000032041571"}}}'
```

Le troisième renvoie l'article 1240 du Code civil, précédé de son identifiant, de son état et de sa date
d'entrée en vigueur. C'est cette ligne de référence qui voyage jusqu'à la réponse finale de l'assistant — et
que vous pouvez contrôler.

## Bien formuler la question

Les outils fonctionnent mieux avec une question découpée qu'avec une demande globale. Comparez :

- « Que dit la jurisprudence sur la responsabilité ? » — trop large, l'assistant choisira au hasard.
- « Décisions de la 2ᵉ chambre civile depuis 2020 sur la garde d'une chose sans vie » — `judilibre_rechercher`
  avec `chamber=civ2`, `date_start=2020-01-01`, puis `judilibre_decision` sur les pourvois retenus.

Pour une question de fond, demandez explicitement les deux listes : les décisions *pertinentes* et les
décisions *récentes*. `jurisprudence_question` le fait en deux appels et déduplique.

## Les limites, dites franchement

- La recherche plein-texte dans les articles et les textes n'est pas encore servie : demandez un texte par son
  identifiant, ou cherchez d'abord la référence ailleurs.
- Les décisions ne sont pas toutes là : ce que JUDILIBRE ne publie pas n'existe pas ici, et une décision retirée
  de la source cesse d'être servie.
- Le relais JUDILIBRE consomme un quota partagé : gardez vos requêtes cachables, évitez les balayages.
- Rien ici ne remplace une vérification sur la publication officielle quand la date ou la rédaction est
  contestée.

## À faire ensuite

1. Collez la configuration dans votre client, redémarrez-le.
2. Demandez `tools/list` pour voir les schémas de paramètres — ce sont les mêmes que le contrat REST.
3. Testez sur un article que vous connaissez par cœur. Si la réponse diffère de Légifrance, écrivez-nous :
   c'est un défaut, et il est traité comme tel.
