---
title: "Le serveur MCP est public"
slug: le-serveur-mcp-est-public
description: "Sept outils pour faire lire le Code civil et JUDILIBRE par un assistant, à une seule adresse, sans clé ni compte. Ce que ça change, ce que ça ne dit pas."
categorie: Actualité
date: 2026-12-20
lecture: 3 min
auteur: e-actes
---

Le serveur MCP est ouvert à tous, sans authentification : `https://mcp.e-actes.app/mcp`. Une configuration,
deux lignes, et votre assistant peut lire un article consolidé, chercher une décision de la Cour de cassation,
ou lister les décisions qui appliquent un texte.

## Ce qui est exposé

Transport « Streamable HTTP » de Model Context Protocol : JSON-RPC 2.0 sur `POST`, méthodes `initialize`,
`ping`, `tools/list`, `tools/call`, lots acceptés, notifications en `202`. Versions de protocole
`2025-06-18`, `2025-03-26`, `2024-11-05`.

Sept outils, servis par les mêmes services que l'API REST :

- `legifrance_consulter` — texte complet par identifiant, version à date, lecture par morceaux ;
- `judilibre_rechercher` — recherche de décisions avec les filtres officiels ;
- `judilibre_decision` — texte pseudonymisé d'une décision ;
- `judilibre_citant_article` — décisions qui visent un article, les plus récentes d'abord ;
- `jurisprudence_question` — sur une question, décisions pertinentes *et* récentes, dédupliquées ;
- `judilibre_taxonomie` — valeurs possibles des filtres ;
- `legifrance_rechercher` — déclarée, répond `501` avec l'outil de replacement tant que `/search` n'est pas servi.

Les réponses sont du texte français mis en forme pour un contexte de modèle : en-tête avec identifiant, état,
dates, puis le corps ; un texte long est découpé et le morceau suivant se reprend avec le curseur `debut`.

## Un choix d'architecture assumé

Il n'y a pas de second service. Le serveur MCP est un `@RestController` de l'API : les outils appellent les
mêmes services que `/legifrance` et `/judilibre`, donc les mêmes données, les mêmes chemins de cache, les mêmes
tests. Ajouter un outil, c'est ajouter un `Tool` dont les paramètres sont déclarés une fois — schéma JSON pour
l'assistant, validation de ce qui revient — et dont la mise en forme est une fonction pure, testée sur des
réponses réelles enregistrées.

Côté confidentialité : les journaux gardent l'adresse IP, l'outil appelé, la durée, l'erreur éventuelle. Jamais
la question.

## Ce que ça ne fait pas

Pas de compte, donc pas de quota individuel, pas de débit garanti, pas de facture. L'accès public est un accès
d'appoint : s'il sature, il est limité, pas priorisé. Les offres payantes ajoutent une clé, un quota
mensuel, un débit réservé et une assistance ; une instance dédiée se chiffre sur devis — voir la page Tarifs.

Et surtout : un assistant qui cite n'est pas un assistant qui vérifie. Les outils donnent l'identifiant et la
date pour que la vérification soit possible, pas pour qu'elle soit facultative.

## Essayer maintenant

```bash
curl -sS -X POST https://mcp.e-actes.app/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

Puis, dans votre client, ajoutez l'URL et posez une question qui a une réponse écrite :
« Article 1240 du Code civil, que dit la jurisprudence de la deuxième chambre civile depuis 2020 ? »
