---
title: "La version d'un article à une date donnée"
slug: version-d-un-article-a-une-date-donnee
description: "Un article n'est pas une chaîne de caractères, c'est une chronologie. Comment demander la rédaction en vigueur à une date, retrouver la précédente, et dater une modification."
categorie: Guide
date: 2026-12-12
lecture: 5 min
auteur: e-actes
---

Citer « l'article 1240 du Code civil » ne dit rien de la rédaction que l'on cite. Entre le Code de 1804 et
aujourd'hui, le texte a été renuméroté, réécrit, et sa date d'entrée en vigueur change ce qu'il impose. Une
requête bien construite répond sur ce point.

## Demander l'article, puis la version

L'opération de base prend un identifiant technique :

```bash
curl -X POST https://api.legi.e-actes.app/legifrance/consult/getArticle \
  -H 'Content-Type: application/json' \
  -d '{"id": "LEGIARTI000032041571"}'
```

La réponse porte `etat`, `dateDebut`, `dateFin`, le `numero`, le titre du texte porteur, et surtout
`articleVersions` : la liste chronologique des versions du document, chacune avec son propre identifiant et sa
date de début.

```json
{
  "article": {
    "id": "LEGIARTI000032041571",
    "etat": "VIGUEUR",
    "dateDebut": "2016-10-01",
    "dateFin": "2999-01-01",
    "numero": "1240",
    "articleVersions": {
      "version": [
        { "id": "LEGIARTI000006334610", "dateDebut": "1804-03-21" },
        { "id": "LEGIARTI000006334609", "dateDebut": "2016-10-01" }
      ]
    }
  },
  "executionTime": 11
}
```

Deux lectures utiles. La date `2999-01-01` est celle de la Direction de l'information légale et administrative
(DILA) pour « pas de fin prévue » : elle est conservée
telle quelle, et non remplacée par `null`, pour que la distinction entre *sans fin connue* et *abrogé à une
date* reste lisible.

## Connaître la rédaction d'une date

Pour un fait survenu le 4 mars 2015, la version courante n'est pas la bonne. Le chemin est :

1. `consult/getArticle` sur l'identifiant courant, pour obtenir `articleVersions`.
2. Choisir la version dont `dateDebut` précède la date cherchée, la plus proche.
3. rappeler l'opération avec l'`id` de cette version — ou passer la date au champ de version si votre client
   l'expose.

C'est aussi ce que fait l'outil MCP `legifrance_consulter` avec son paramètre `version` : il renvoie le texte à
la date, et l'identifiant de la version retenue dans l'en-tête de sa réponse.

## Renumérotation et anciens identifiants

Un numéro ne désigne pas un article. Après la réforme des obligations, l'ancien 1382 est devenu 1240. Trois
opérations s'en occupent :

| Situation | Opération |
|---|---|
| Retouver l'article `1240` dans tous les textes où ce numéro existe | `consult/sameNumArticle` |
| Suivre une correspondance ancienne ↔ nouvelle rédaction | `consult/concordanceLinksArticle` |
| Repartir d'un identifiant périmé | `consult/getCodeWithAncienId` |

À quoi s'ajoutent les liens : `consult/relatedLinksArticle` donne, dans les deux sens, qui cite l'article et ce
qu'il cite — avec le type de lien (modification, abrogation, application).

## Un article vit dans une structure

`contexte` porte la chaîne des titres au-dessus de l'article : loi ou ordonnance porteuse, code, livre, titre,
chapitre, section. Le dump réel impose jusqu'à douze niveaux de tables des matières imbriquées ; le champ est
une liste de niveaux, pas un tuple fixe. Pour lire la structure complète d'un texte, prenez
`consult/legiPart` ou la table des matières (`consult/code/tableMatieres`, `consult/legi/tableMatieres`).

## Trois pièges classiques

- **Confondre texte et article.** `LEGITEXT…` désigne le texte, `LEGISCTA…` une section, `LEGIARTI…` un article.
  Ils ne sont pas interchangeables dans une requête.
- **Ignorer le fonds.** Un même document existe parfois en copie « en vigueur » et « non en vigueur » — 15 542
  documents du dump sont dans ce cas, et les deux copies *diffèrent*. Les lectures courantes
  en élisent une de façon déterministe ; si vous traitez les identifiants en base, gardez la clé complète.
- **Croire qu'une absence vaut réponse.** Une opération non servie répond `501`, un article inconnu répond avec
  `article: null` — comme l'API officielle. Traitez les deux cas.

## Vérifier soi-même

Reprenez une décision que vous connaissez, takez la date du fait, et comparez la rédaction obtenue avec celle
citée par la juridiction. Si elle diffère de la publication officielle, le problème est chez nous :
`support@e-actes.app`, avec l'identifiant et la date.
