---
title: "L’ingénierie de contexte, expliquée aux avocats"
slug: l-ingenierie-de-contexte-expliquee-aux-avocats
description: "Pourquoi un assistant IA se trompe sur le droit, et comment on le fait juste : lui donner à lire la bonne source, à la bonne date, à la bonne taille, au moment où il répond."
categorie: Guide
date: 2026-12-21
lecture: 5 min
auteur: e-actes
---

Un assistant IA ne sait que deux choses : ce qu’il a appris pendant son entraînement, et ce qu’on lui donne à
lire au moment où il répond. Le second ensemble s’appelle son **contexte**. L’**ingénierie de contexte**,
c’est l’art de choisir ce qu’il lit : les bons documents, les bonnes règles, dans la bonne quantité.

## Pourquoi la mémoire ne suffit pas

Sur le droit, ce qu’un modèle a appris pendant son entraînement pose trois problèmes :

- **Il s’arrête à une date.** Une réforme postérieure lui est inconnue.
- **Il mélange les versions.** Il a lu l’ancienne et la nouvelle rédaction d’un article, sans toujours savoir
  laquelle s’applique.
- **Il comble les vides.** Faute de source, il produit une citation plausible : un arrêt qui pourrait exister.

Aucun de ces défauts ne se corrige en demandant à l’assistant d’être prudent. Il se corrige en lui faisant
lire la source.

## Le bon contexte, pour un juriste

Le bon contexte pour une question de droit tient en quatre exigences, que mcp.e-actes.app est conçu pour
remplir.

| Exigence | Ce que fait le serveur |
|---|---|
| **La bonne source** | les textes consolidés de Légifrance et les décisions de Judilibre, sans réécriture |
| **La bonne date** | l’article dans sa version applicable au jour des faits, pas dans celle d’aujourd’hui |
| **La bonne taille** | le passage utile ; un texte long arrive par morceaux, rien n’est tronqué sans que l’assistant le sache |
| **Une référence** | en tête de chaque réponse, l’identifiant et la date du texte, ou la juridiction et le numéro de la décision |

Trop peu de contexte, l’assistant invente. Trop, il se perd dans un dossier de trois cents pages et passe à
côté de l’essentiel. Le serveur lui donne ce qu’il demande, et seulement cela.

## Le contexte du dossier

La question de droit n’est que la moitié du contexte. L’autre moitié, c’est le dossier : les conclusions, les
pièces, les délais. C’est le rôle d’e-actes.app, le plugin Obsidian pour cabinets d’avocats :

- les dossiers y sont rangés en notes reliées, que l’assistant lit comme un collaborateur, en suivant les
  liens de l’acte vers les pièces ;
- les règles du cabinet lui sont écrites (« ne jamais inventer une jurisprudence », « ne jamais renuméroter une
  pièce ») ;
- et il ne travaille que sur une **copie anonymisée**, où chaque nom est remplacé par un jeton.

L’assistant lit le dossier dans e-actes.app et le droit sur mcp.e-actes.app. Vers ce serveur ne partent que des
questions de droit : jamais un nom, jamais un fait du dossier.

## Ce qui ne change pas

Un assistant qui a lu la source cite juste plus souvent ; il ne vous dispense pas de vérifier. C’est pourquoi
chaque réponse porte sa référence : le contrôle prend quelques secondes, et il reste le vôtre.
