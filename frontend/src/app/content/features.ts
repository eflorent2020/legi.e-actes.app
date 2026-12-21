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
    icon: 'spark',
    title: 'Sept outils pour les assistants IA',
    text: 'Un serveur MCP public, sans clé ni jeton : Claude, Cursor, Cline ou votre agent interrogent le droit français et répondent avec la référence.',
    to: '/fonctionnalites#mcp',
    toLabel: 'MCP',
  },
  {
    icon: 'book',
    title: 'Le texte consolidé, dans son contexte',
    text: 'L’article demandé avec son numéro, son état, ses dates et les titres qui l’encadrent — livre, titre, chapitre, section, jusqu’à douze niveaux de table des matières.',
    to: '/sources#legi',
    toLabel: 'Fond LEGI',
  },
  {
    icon: 'clock',
    title: 'Une chronologie, pas un instantané',
    text: 'Chaque version d’un article est conservée : ce qui était écrit au 1ᵉʳ mars 2020, ce qui l’est aujourd’hui, ce qui le sera après la prochaine loi.',
    to: '/sources#legi',
    toLabel: 'Versions datées',
  },
  {
    icon: 'scales',
    title: 'La jurisprudence des cours',
    text: 'Les décisions de la Cour de cassation et des cours d’appel, leurs filtres officiels — chambre, formation, solution, date, publicité — et le texte pseudonymisé.',
    to: '/sources#judilibre',
    toLabel: 'JUDILIBRE',
  },
  {
    icon: 'link',
    title: 'Les liens qui font foi',
    text: 'Textes appliqués, citations, concordances, articles de même numéro, anciens identifiants : la trame entre les textes, pas seulement les textes.',
    to: '/sources#legi',
    toLabel: 'Liens entre textes',
  },
  {
    icon: 'shield',
    title: 'Un contrat, pas une approximation',
    text: 'Les réponses suivent la swagger de PISTE, champ par champ, testées contre des réponses enregistrées de l’API officielle. Non implémenté répond 501.',
    to: '/sources',
    toLabel: 'Inventaire des corpus',
  },
] as const;

export const FEATURE_GROUPS: FeatureGroup[] = [
  {
    id: 'mcp',
    flagship: true,
    eyebrow: 'Serveur MCP',
    title: 'Le droit français dans Claude, Cursor ou votre agent — avec la référence',
    intro: 'Votre IA interroge les bases officielles en temps réel, cite précisément l\'article ou la décision, et vous renvoie directement vers le texte authentique.',
    icon: 'spark',
    badges: ['Sources publiques', 'Confidentialité', 'MCP · JSON-RPC sur HTTP'],
    points: [
      {
        label: 'Configuration simple et standardisée',
        detail:
          'Tous les assistants IA sauront vous aider a configurer notre MCP a l\'aide de sa simple adresse',
      },
      {
        label: 'Des réponses pensées pour vous faciliter le travail',
        detail:
          'Les réponses sont optimisées pour que l’assistant cite ou vérifie le texte officiel, sa date et sa référence.',
      },
    ],
    tools: [
      {
        name: 'legifrance_consulter',
        served: true,
        detail:
          'Le texte complet d’un document par son identifiant — LEGIARTI…, LEGISCTA…, LEGITEXT… — à la date demandée, avec lecture par morceaux pour les textes longs.',
      },
      {
        name: 'judilibre_rechercher',
        served: true,
        detail:
          'La recherche de décisions avec les filtres officiels : chambre, formation, type, solution, dates, publication, zone. Les valeurs du contrat, pas une taxonomie inventée.',
      },
      {
        name: 'judilibre_decision',
        served: true,
        detail:
          'Le texte pseudonymisé intégral d’une décision, avec sommaire, thèmes, métadonnées et les textes visés.',
      },
      {
        name: 'judilibre_citant_article',
        served: true,
        detail:
          'Les décisions qui appliquent un article donné — la zone « textes appliqués » — de la plus récente à la plus ancienne.',
      },
      {
        name: 'jurisprudence_question',
        served: true,
        detail:
          'Une question de droit posée en français, et l’outil renvoie les décisions publiées les plus pertinentes et les plus récentes, en un seul appel.',
      },
      {
        name: 'judilibre_taxonomie',
        served: true,
        detail:
          'Les valeurs possibles d’un filtre, avec leur libellé : chamber, solution, type, location. L’assistant ne devine pas une valeur de filtre.',
      },
      {
        name: 'legifrance_rechercher',
        served: false,
        detail:
          'La recherche plein-texte Légifrance',
      },
    ],
    links: [
      { label: 'Brancher un assistant (guide)', to: '/ressources/connecter-un-assistant-ia-au-droit-francais' },
      { label: 'La carte du serveur — GET /mcp', to: 'https://mcp.e-actes.app/mcp', external: true },
    ],
  },
];
