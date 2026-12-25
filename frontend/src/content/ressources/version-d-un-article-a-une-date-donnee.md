---
title: "La version d’un article à une date donnée"
slug: version-d-un-article-a-une-date-donnee
description: "Un article n’est pas un texte figé mais une suite de rédactions. Comment faire lire à votre assistant la version applicable au jour des faits, et éviter les pièges de la renumérotation."
categorie: Guide
date: 2026-12-12
lecture: 4 min
auteur: alex-app.fr
---

Citer « l’article 1240 du Code civil » ne dit rien de la rédaction que l’on cite. Un article a été modifié,
renuméroté, abrogé ; la règle applicable à un litige est celle en vigueur au jour des faits, pas celle
d’aujourd’hui. C’est l’erreur la plus fréquente d’un assistant IA laissé à sa mémoire : il cite la version
qu’il a apprise, sans date.

## Ce que fait l’assistant

Branché sur mcp.alex-app.fr, l’assistant lit un article **dans sa version à une date**. Les textes viennent
des archives ouvertes de Légifrance, qui conservent chaque rédaction avec sa date de début et, le cas échéant,
de fin.

Demandez-lui par exemple :

> Donne-moi la rédaction de l’article L. 1234-1 du Code du travail applicable au 12 janvier 2019, puis la
> rédaction actuelle, et dis-moi ce qui a changé.

L’assistant lit les deux versions et vous rend, pour chacune, sa date de début et son identifiant
Légifrance : vous pouvez vérifier sur le site officiel.

## Trois réflexes

- **Toujours donner la date.** Date des faits, de l’acte, de la décision attaquée : c’est elle qui
  détermine le texte applicable.
- **Demander l’état.** En vigueur, abrogé, modifié depuis : l’assistant le lit dans la réponse, demandez-lui de
  vous le dire.
- **Comparer les rédactions.** Quand deux dates encadrent une réforme, faites lire les deux versions : l’écart
  est souvent l’argument.

## Le piège de la renumérotation

Un numéro ne désigne pas toujours le même article. Depuis la réforme du droit des obligations, entrée en
vigueur le 1ᵉʳ octobre 2016, l’ancien article 1382 du Code civil est devenu l’article 1240. Pour des faits
antérieurs, c’est l’ancien article qu’il faut lire, sous son ancien numéro.

Dites-le à l’assistant : « pour des faits de 2014, lis l’article applicable à cette date, sous sa
numérotation d’alors ». Et vérifiez le numéro qu’il vous rend.

## Ce qui n’est pas couvert

- Les textes non consolidés du Journal officiel ne sont pas encore servis.
- La doctrine, les commentaires et les notes de jurisprudence ne font pas partie des sources.

## Vérifier soi-même

Prenez une décision que vous connaissez, demandez à l’assistant l’article à la date des faits, et comparez
avec la rédaction que cite la juridiction. Si elle diffère de la publication officielle, le problème est chez
nous : écrivez à `contact@alex-app.fr` avec la référence et la date.
