---
title: "Connecter un assistant IA au droit français"
slug: connecter-un-assistant-ia-au-droit-francais
description: "Avec e-actes.app ou avec votre assistant habituel : comment brancher mcp.e-actes.app, comment poser vos questions pour obtenir des réponses vérifiables, et ce qu’il ne faut pas en attendre."
categorie: Guide
date: 2026-12-21
lecture: 6 min
auteur: e-actes
---

Un assistant qui répond sur le droit sans lire la source finit par inventer : un article mal daté, une
rédaction abrogée, un arrêt qui n’existe pas. Le brancher sur mcp.e-actes.app, c’est lui donner les moyens
d’aller lire le texte et la jurisprudence avant de répondre, et de vous en donner la référence.

## Deux façons de le brancher

**Avec e-actes.app.** Le plugin pour Obsidian branche son assistant sur ce serveur. Vous n’avez rien à
configurer au-delà de votre compte e-actes.app, et l’assistant travaille sur une copie anonymisée de vos
dossiers.

**Avec votre assistant habituel.** Tout assistant compatible MCP qui accepte un serveur par son adresse
convient : Claude (Claude Desktop, Claude Code), ChatGPT, Cursor, Cline… Il suffit de lui déclarer l’adresse du serveur, avec
votre compte e-actes.app :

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

Le mode d’emploi exact dépend de l’assistant ; si vous bloquez, écrivez-nous, nous faisons le branchement avec
vous.

## Ce que l’assistant peut alors faire

| Vous demandez | L’assistant va lire |
|---|---|
| « Que disait l’article 1240 du Code civil au 1ᵉʳ mars 2015 ? » | l’article dans sa version à cette date |
| « Quels arrêts appliquent l’article L. 1235-3 du Code du travail ? » | les décisions rendues à son visa, les plus récentes d’abord |
| « Où en est la jurisprudence sur la prestation compensatoire et la durée du mariage ? » | la jurisprudence publiée la plus pertinente et la plus récente |
| « Lis l’arrêt n° 18-19.080 et résume sa solution. » | le texte intégral de la décision |

Chaque fois, la réponse revient avec sa référence : identifiant et date de version pour un texte ; juridiction,
chambre, date et numéro pour une décision.

## Bien poser la question

L’assistant choisit mieux ses lectures quand la question est précise.

- **Donnez la date.** « L’article applicable au jour du licenciement, le 12 janvier 2019 » plutôt que
  « l’article ».
- **Donnez le texte.** Un numéro d’article et son code valent mieux qu’une notion vague.
- **Demandez les deux listes.** Sur une question de fond, demandez les décisions *pertinentes* et les
  décisions *récentes* : c’est ainsi qu’on repère un revirement.
- **Demandez les références.** « Cite la juridiction, la date et le numéro de chaque décision » : vous
  vérifierez plus vite.

## Ce qui part vers le serveur

L’assistant n’envoie que les paramètres de ses recherches : un article, un code, une notion, une période. Pas
le dossier sur lequel il travaille. Le serveur ne stocke pas ces recherches : il ne garde que votre volume
d’utilisation. Ce que l’assistant lit de
vos documents part en revanche chez le fournisseur du modèle d’IA : sur un dossier client, faites-le travailler
sur une copie anonymisée, comme le fait e-actes.app.

## Les limites, dites franchement

- Judilibre ne contient que ce qui est publié : une décision absente de la base n’existe pas pour
  l’assistant, et la chambre du conseil n’est pas diffusée.
- L’assistant ne filtre pas encore par siège de juridiction.
- Un assistant qui cite n’est pas un assistant qui vérifie : contrôlez les références avant de les porter dans
  un acte.

## Pour commencer

1. Demandez votre accès depuis la page [Contact](/contact).
2. Installez e-actes.app, ou déclarez l’adresse du serveur dans votre assistant.
3. Posez une question dont vous connaissez la réponse, et comparez avec Légifrance.
