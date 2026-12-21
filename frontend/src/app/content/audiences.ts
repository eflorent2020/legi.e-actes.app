/**
 * « Pour qui ? » : les métiers, ce qu'ils cherchent, ce qu'ils obtiennent, l'offre conseillée.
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
    title: 'Vérifier avant de plaider',
    need:
      'Un article n’est pas figé. Entre deux éditions d’un mémo, la rédaction a changé, l’abrogation a pris effet, une décision est tombée. Il faut la version du jour — et celle du jour où l’on écrit.',
    jobs: [
      {
        title: 'Dater la bonne rédaction',
        text: 'Demander l’article à la date de l’accord, à la date de la décision attaquée, à aujourd’hui, et montrer l’écart sans ouvrir trois onglets.',
      },
      {
        title: 'Trouver ce qui applique le texte',
        text: 'Lister les décisions qui visent l’article, les plus récentes en tête, avec la chambre et la solution — le point d’appui d’un moyen.',
      },
      {
        title: 'Écrire la citation juste',
        text: 'Numéro, identifiant, date, publication : la référence complète, prête à coller en note de bas de page.',
      },
    ],
    uses: ['versions à date', 'décisions citant un article', 'texte intégral pseudonymisé', 'identifiants et ELI'],
    plan: 'Cabinet',
  },
  {
    id: 'juristes',
    icon: 'contract',
    label: 'Juristes d’entreprise',
    title: 'Suivre ce qui change pour vous',
    need:
      'Un parc de textes à surveiller — le secteur, les obligations, les sanctions. Et des questions qui reviennent, posées par des non-juristes, auxquelles il faut répondre vite et sourcé.',
    jobs: [
      {
        title: 'Surveiller un périmètre',
        text: 'Suivre les modifications d’un code, d’une section, d’un règlement : la table des matières et les versions racontent le changement.',
      },
      {
        title: 'Répondre en interne, sourcé',
        text: 'Un assistant branché sur MCP répond avec la référence ; le juriste valide, il ne refait pas la recherche.',
      },
      {
        title: 'Alimenter la base documentaire',
        text: 'Le texte consolidé entre dans la GED ou le contrat, en HTML ou en extraction propre, avec sa date.',
      },
    ],
    uses: ['structures et tables des matières', 'serveur MCP', 'exports HTML', 'historique des versions'],
    plan: 'Cabinet',
  },
  {
    id: 'etudiants',
    icon: 'graduation',
    label: 'Étudiants et enseignants',
    title: 'Travailler sur le texte, pas sur le résumé',
    need:
      'Les manuels résument, les sites résument les manuels. Pour un commentaire d’arrêt ou une dissertation, il faut le texte, sa date, et les décisions qui l’interprètent — gratuitement.',
    jobs: [
      {
        title: 'Lire le texte à la date de l’arrêt',
        text: 'Un ancien article, une ancienne rédaction : la chronologie est publique, sans compte.',
      },
      {
        title: 'Construire une bibliographie',
        text: 'Identifiants stables et liens vers les textes appliqués : la citation se vérifie, la note se construit.',
      },
      {
        title: 'Comprendre une base de données juridique',
        text: 'Une API documentée, un contrat public, des exemples : le droit et l’informatique se rencontrent au même endroit.',
      },
    ],
    uses: ['accès gratuit', 'versions anciennes', 'décisions publiées', 'contrat d’API ouvert'],
    plan: 'Découverte',
  },
  {
    id: 'developpeurs',
    icon: 'code',
    label: 'Développeurs et éditeurs de LegalTech',
    title: 'Une brique, pas un projet',
    need:
      'Brancher le droit français dans un produit demande de la donnée fiable, un contrat stable et des performances tenues. Le reste du temps, il doit aller dans le produit.',
    jobs: [
      {
        title: 'Partir d’un contrat, pas d’un scraping',
        text: 'Swagger et OpenAPI téléchargeables, mêmes noms de champs que PISTE : vos types se génèrent, vos tests se écrivent.',
      },
      {
        title: 'Un seul appel pour un écran',
        text: 'Article, contexte, versions, liens : ce que l’écran demande, en une requête, en JSON, sans authentification au départ.',
      },
      {
        title: 'Tenir la charge',
        text: 'Cache amont d’une semaine sur JUDILIBRE, Elasticsearch pour les recherches, réponses mesurées dans executionTime.',
      },
    ],
    uses: ['contrat OpenAPI', 'CORS ouvert', 'healthchecks', '501 explicites'],
    plan: 'Sur devis',
  },
  {
    id: 'ia',
    icon: 'spark',
    label: 'Assistants et agents IA',
    title: 'Des réponses qui citent',
    need:
      'Un modèle qui invente un article est un risque professionnel. Branché sur des outils qui lisent la source, il répond avec l’identifiant, la date, le texte — vérifiable.',
    jobs: [
      {
        title: 'Configurer en deux lignes',
        text: 'Une URL, aucun jeton : Claude Code, Cursor, Cline, ou votre propre agent en HTTP streamable.',
      },
      {
        title: 'Découper les longs textes',
        text: 'Les réponses sont formatées pour un contexte de modèle, avec un curseur pour reprendre où l’on s’est arrêté.',
      },
      {
        title: 'Ne pas halluciner le vide',
        text: 'Une opération non servie répond 501 avec l’outil à la place ; l’agent le lit, change d’outil, n’invente pas.',
      },
    ],
    uses: ['7 outils MCP', 'sorties en français', 'curseur de lecture', 'références dans chaque réponse'],
    plan: 'Cabinet',
  },
];

/** Les usages, en une phrase, tels qu'ils arrivent vraiment. */
export const USE_CASES = [
  {
    icon: 'pen',
    title: 'Un mémoire, ce matin',
    text: 'Poser la question à l’assistant, obtenir l’article à la date de l’espèce et trois décisions récentes qui l’appliquent, vérifier la référence et écrire.',
  },
  {
    icon: 'radar',
    title: 'Une veille qui ne dépend de personne',
    text: 'Répliquer les textes d’un périmètre dans son propre entrepôt, en rejouant les deltas DILA, sans appeler un fournisseur à chaque lecture.',
  },
  {
    icon: 'terminal',
    title: 'Un produit qui cite',
    text: 'Ajouter à une application métier l’écran « texte consolidé » et l’onglet « jurisprudence », avec les identifiants officiels dans l’URL.',
  },
  {
    icon: 'book-open',
    title: 'Un cours, un TD, un mémoire de master',
    text: 'Faire travailler les étudiants sur la rédaction d’un article à une date donnée plutôt que sur sa citation de seconde main.',
  },
] as const;
