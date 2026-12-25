/**
 * « Pour qui ? » : les métiers, ce qu'ils cherchent, ce qu'ils obtiennent, l'offre conseillée.
 * Les avocats d'abord : le site leur parle en premier.
 */

export interface Audience {
  id: string;
  icon: string;
  label: string;
  title: string;
  need: string;
  jobs: { title: string; text: string }[];
  uses: string[];
  plan: string;
}

export const AUDIENCES: Audience[] = [
  {
    id: 'avocats',
    icon: 'briefcase',
    label: 'Avocats',
    title: 'Un assistant qui cite juste, sur un dossier qui reste secret',
    need:
      'Un assistant IA fait gagner des heures de recherche, à deux conditions : qu’il cite le droit applicable et non un souvenir approximatif, et qu’il ne lève pas le secret professionnel. Branché sur ce serveur, il lit la source avant de répondre ; avec alex-app.fr, il travaille sur une copie anonymisée du dossier.',
    jobs: [
      {
        title: 'Critiquer des conclusions avant dépôt',
        text: 'L’assistant vérifie chaque texte invoqué dans sa version au jour de l’acte, contrôle les arrêts cités et cherche la jurisprudence plus récente ou contraire.',
      },
      {
        title: 'Trouver l’arrêt qui porte le moyen',
        text: 'Les décisions rendues au visa d’un article, les plus récentes en tête, avec la chambre, la solution et le numéro de pourvoi.',
      },
      {
        title: 'Écrire la citation juste',
        text: 'Juridiction, date, numéro, publication au Bulletin : la référence complète, vérifiable avant de la porter dans l’acte.',
      },
    ],
    uses: ['versions à date', 'décisions au visa d’un article', 'jurisprudence récente', 'avec alex-app.fr'],
    plan: 'Cabinet',
  },
  {
    id: 'juristes',
    icon: 'contract',
    label: 'Juristes d’entreprise',
    title: 'Répondre vite, et sourcé',
    need:
      'Les questions arrivent des opérationnels et appellent une réponse rapide. L’assistant branché sur la source répond avec la référence ; le juriste valide au lieu de refaire la recherche.',
    jobs: [
      {
        title: 'Répondre à une question interne',
        text: 'Le texte applicable, les décisions récentes, la référence à transmettre : une réponse argumentée en quelques minutes.',
      },
      {
        title: 'Suivre une rédaction dans le temps',
        text: 'Comparer la version d’un article au jour d’un contrat et aujourd’hui, pour voir ce qui a changé et depuis quand.',
      },
      {
        title: 'Préparer une note',
        text: 'Les textes et les décisions arrivent avec leurs références : la note se construit sur des sources vérifiables.',
      },
    ],
    uses: ['versions à date', 'jurisprudence sur une question', 'références complètes'],
    plan: 'Cabinet',
  },
  {
    id: 'etudiants',
    icon: 'graduation',
    label: 'Étudiants et enseignants',
    title: 'Travailler sur le texte, pas sur le résumé',
    need:
      'Pour un commentaire d’arrêt ou une dissertation, il faut le texte à la date de l’arrêt et les décisions qui l’interprètent. L’assistant les lit pour vous ; à vous de raisonner.',
    jobs: [
      {
        title: 'Lire le texte à la date de l’arrêt',
        text: 'L’ancienne rédaction d’un article, celle qu’appliquait la Cour, et non celle d’aujourd’hui.',
      },
      {
        title: 'Retrouver la jurisprudence',
        text: 'Les arrêts publiés sur une question, les plus pertinents et les plus récents, avec leur référence.',
      },
      {
        title: 'Citer correctement',
        text: 'Juridiction, date, numéro : la citation se vérifie, la bibliographie se construit.',
      },
    ],
    uses: ['offre gratuite', 'versions anciennes', 'arrêts publiés'],
    plan: 'Découverte',
  },
  {
    id: 'developpeurs',
    icon: 'code',
    label: 'Éditeurs et développeurs',
    title: 'Le droit français dans votre logiciel',
    need:
      'Pour un éditeur de logiciel juridique, le serveur MCP et une API au format du contrat Légifrance de PISTE, avec un relais Judilibre : la donnée officielle, sans maintenir un connecteur.',
    jobs: [
      {
        title: 'Partir d’un contrat publié',
        text: 'Les contrats OpenAPI sont téléchargeables : vos types se génèrent, vos tests s’écrivent.',
      },
      {
        title: 'Brancher un agent',
        text: 'Les mêmes outils MCP que ceux de nos utilisateurs, dans votre propre agent.',
      },
      {
        title: 'Une instance dédiée',
        text: 'Quota négocié, débit réservé, déploiement chez vous : sur devis.',
      },
    ],
    uses: ['contrat OpenAPI', 'outils MCP', 'instance dédiée'],
    plan: 'Sur devis',
  },
];

/** Les usages, en une phrase, tels qu'ils arrivent vraiment. */
export const USE_CASES = [
  {
    icon: 'pen',
    title: 'Des conclusions adverses, ce matin',
    text: 'Dans alex-app.fr, sur la copie anonymisée : l’assistant vérifie les textes et les arrêts cités, trouve la jurisprudence contraire et rédige une note de critique.',
  },
  {
    icon: 'clock',
    title: 'Un litige né il y a cinq ans',
    text: 'L’article dans sa rédaction au jour des faits, et non dans celle d’aujourd’hui, avec la loi qui l’a modifié depuis.',
  },
  {
    icon: 'scales',
    title: 'Un moyen à étayer',
    text: 'Les décisions rendues au visa du texte invoqué, les plus récentes en tête : l’arrêt qui porte le moyen, et celui qui le contredit.',
  },
  {
    icon: 'book-open',
    title: 'Un commentaire d’arrêt',
    text: 'Le texte appliqué par la Cour à la date de l’arrêt, et les décisions publiées qui l’ont interprété depuis.',
  },
] as const;
