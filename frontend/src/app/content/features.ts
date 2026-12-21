/**
 * « Ce que fait le produit ». La page /fonctionnalités est **le serveur MCP** : un groupe,
 * affiché tel quel par le gabarit. `HOME_PREVIEW` sélectionne les cartes montrées en accueil.
 *
 * Ce qui relève des **sources** — quels corpus, quelle couverture, quel calendrier — et les
 * opérations API ne se documentent plus ici : voir `sources.ts` et la page /sources.
 */

export interface FeaturePoint {
  label: string;
  detail?: string;
}

/** Un outil du serveur MCP, tel que `tools/list` le déclare. */
export interface McpTool {
  name: string;
  /** `false` : l’outil est déclaré mais répond 501 tant que l’opération n’est pas servie. */
  served: boolean;
  detail: string;
}

export interface FeatureGroup {
  id: string;
  eyebrow: string;
  title: string;
  intro: string;
  icon: string;
  points: FeaturePoint[];
  /** Les sept outils, affichés en liste avec leur statut. */
  tools?: McpTool[];
  /** Groupe traité comme tête de page (encadré, mise en avant). */
  flagship?: boolean;
  /** Étiquettes du groupe phare, affichées sous le titre. */
  badges?: string[];
  /** Liens de sortie : guide, contrat, endpoint. */
  links?: { label: string; to: string; external?: boolean }[];
  etat?: string;
}

export const HOME_PREVIEW = [
  {
    icon: 'clock',
    title: 'Le texte à la date des faits',
    text: 'L’article tel qu’il était rédigé au jour du contrat, du licenciement ou de la décision attaquée, et tel qu’il l’est aujourd’hui. L’assistant ne mélange plus les versions.',
    to: '/sources#legi',
    toLabel: 'Les versions datées',
  },
  {
    icon: 'scales',
    title: 'Les décisions qui appliquent l’article',
    text: 'Les arrêts rendus au visa d’un texte, les plus récents en tête, avec la chambre, la date et la solution : le point d’appui d’un moyen.',
    to: '/sources#judilibre',
    toLabel: 'Judilibre',
  },
  {
    icon: 'search',
    title: 'L’état du droit sur une question',
    text: 'Sur une question posée en français, la jurisprudence publiée la plus pertinente et la plus récente, réunies en deux listes pour ne pas manquer un revirement.',
    to: '/fonctionnalites#mcp',
    toLabel: 'Les outils',
  },
  {
    icon: 'link',
    title: 'Des citations vérifiables',
    text: 'Chaque réponse porte sa référence : identifiant Légifrance, date de version, juridiction, numéro de pourvoi. Vous contrôlez en un instant ce que l’assistant affirme.',
    to: '/sources',
    toLabel: 'D’où viennent les données',
  },
  {
    icon: 'shield',
    title: 'Rien du dossier ne part',
    text: 'L’assistant n’envoie au serveur que des références et des questions de droit. Le serveur ne stocke pas ces recherches : il ne garde que votre volume d’utilisation.',
    to: '/confidentialite',
    toLabel: 'Confidentialité',
  },
  {
    icon: 'layers',
    title: 'Dans votre cabinet, avec e-actes.app',
    text: 'Le plugin e-actes.app pour Obsidian branche son assistant sur ce serveur et le fait travailler sur une copie anonymisée de vos dossiers.',
    to: '/pour-qui#avocats',
    toLabel: 'Pour les avocats',
  },
] as const;

export const FEATURE_GROUPS: FeatureGroup[] = [
  {
    id: 'mcp',
    flagship: true,
    eyebrow: 'Serveur MCP',
    title: 'Votre assistant va lire le droit, puis il vous répond',
    intro:
      'Un serveur MCP est une prise standard : il donne à votre assistant IA des outils pour aller chercher lui-même un article, une décision ou la jurisprudence sur une question. Vous posez votre question comme à un collaborateur ; l’assistant choisit les outils, lit les sources et vous répond avec leurs références.',
    icon: 'spark',
    badges: ['Légifrance', 'Judilibre', 'Compte e-actes.app'],
    points: [
      {
        label: 'Le bon contexte, au bon moment',
        detail:
          'C’est de l’ingénierie de contexte : au lieu de tout savoir de mémoire, l’assistant lit, au moment de répondre, la version applicable du texte et les décisions utiles. Les textes longs arrivent par morceaux, rien n’est tronqué sans qu’il le sache.',
      },
      {
        label: 'Une référence en tête de chaque réponse',
        detail:
          'Identifiant, état et date de version pour un texte ; juridiction, chambre, date et numéro pour une décision. C’est elle qui voyage jusqu’à la réponse de l’assistant, et qui vous permet de vérifier.',
      },
      {
        label: 'Seules des questions de droit sortent',
        detail:
          'L’assistant transmet un numéro d’article, une notion, une période : jamais le dossier sur lequel il travaille. Le serveur ne stocke pas ces recherches et ne transmet aucune donnée personnelle ; son code est ouvert.',
      },
      {
        label: 'Une absence se dit',
        detail:
          'Une recherche sans résultat le dit clairement, et une décision absente de la base n’est pas présentée comme inexistante : l’assistant ne prend pas un silence pour une absence de droit.',
      },
    ],
    tools: [
      {
        name: 'legifrance_consulter',
        served: true,
        detail:
          'Lire un article, une section ou un texte de Légifrance dans sa version à une date donnée, en entier ou par morceaux pour les textes longs.',
      },
      {
        name: 'judilibre_rechercher',
        served: true,
        detail:
          'Chercher des décisions avec les filtres officiels de Judilibre : chambre, formation, solution, période, publication au Bulletin.',
      },
      {
        name: 'judilibre_decision',
        served: true,
        detail:
          'Lire une décision en entier, dans sa version pseudonymisée, avec son sommaire et les textes qu’elle vise.',
      },
      {
        name: 'judilibre_citant_article',
        served: true,
        detail: 'Trouver les décisions rendues au visa d’un article, de la plus récente à la plus ancienne.',
      },
      {
        name: 'jurisprudence_question',
        served: true,
        detail:
          'Sur une question de droit posée en français, réunir la jurisprudence publiée la plus pertinente et la plus récente, sans doublon.',
      },
      {
        name: 'judilibre_taxonomie',
        served: true,
        detail:
          'Connaître les valeurs possibles d’un filtre (chambres, solutions, juridictions) : l’assistant ne devine pas un code.',
      },
      {
        name: 'legifrance_rechercher',
        served: true,
        detail:
          'Chercher dans Légifrance par mots-clés, quand l’assistant ne connaît pas encore la référence du texte.',
      },
    ],
    links: [
      { label: 'Brancher votre assistant (guide)', to: '/ressources/connecter-un-assistant-ia-au-droit-francais' },
      { label: 'e-actes.app pour Obsidian', to: 'https://www.e-actes.app', external: true },
    ],
  },
];
