import { ROUTES } from './routes';

/** La marque, les liens, les coordonnées : tout ce qui se change au lancement. */
export const SITE = {
  name: 'mcp.e-actes.app',
  legalName: 'mcp.e-actes.app par e-actes',
  baseline: 'Le droit français, à la source.',
  domain: 'mcp.e-actes.app',
  description:
    'Un serveur MCP public — sept outils, sans clé ni inscription — pour que les assistants IA citent le droit français, et derrière, une API conforme au contrat Légifrance et un relais JUDILIBRE : codes, lois, jurisprudences et décisions de justice.',
} as const;

/** L’éditeur du site, tel qu’il doit paraître en application de l’article 19 de la LCEN. */
export const EDITOR = {
  name: 'Maître Isabelle Rostaing-Tayard',
  profession: 'avocat au Barreau de Lyon (toque 1919), exerçant à titre individuel',
  address: '123 rue Garibaldi, 69006 Lyon',
  email: 'support@e-actes.app',
  siren: '529 672 735',
  vat: 'FR 10 529 672 735',
  director: 'Isabelle Rostaing-Tayard',
} as const;

/** L’hébergeur, même article 19 de la LCEN. */
export const HOST = {
  name: 'Scaleway SAS',
  form: 'société par actions simplifiée',
  capital: '142 050,00 €',
  address: '8, rue de la Ville-l’Évêque, 75008 Paris, France',
} as const;

/** Les URL du service : le site est sur `mcp.e-actes.app`, l'API reste sur `api.legi.e-actes.app`. */
export const LINKS = {
  api: 'https://api.legi.e-actes.app',
  legifranceContract: 'https://api.legi.e-actes.app/legifrance-v2.json',
  judilibreContract: 'https://api.legi.e-actes.app/judilibre.json',
  mcp: 'https://mcp.e-actes.app/mcp',
  readiness: '/healthz/readiness',
  app: 'https://mcp.e-actes.app/app',
  code: 'https://github.com/eflorent2020/legi.e-actes.app',
  mail: {
    contact: 'contact@e-actes.app',
    support: 'support@e-actes.app',
    privacy: 'dpo@e-actes.app',
  },
} as const;

/** Navigation principale — six entrées, sans appel à l'action dans l'en-tête. */
export const NAV = [
  { label: 'Fonctionnalités', path: ROUTES.fonctionnalites },
  { label: 'Sources juridiques', path: ROUTES.sources },
  { label: 'Pour qui ?', path: ROUTES.pourQui },
  { label: 'Tarifs', path: ROUTES.tarifs },
  { label: 'Ressources', path: ROUTES.ressources },
  { label: 'Contact', path: ROUTES.contact },
] as const;

/** Plan du site, en pied de page, dans l'ordre de l'arborescence. */
export const FOOTER_COLUMNS = [
  {
    title: 'Produit',
    links: [
      { label: 'Fonctionnalités', path: ROUTES.fonctionnalites },
      { label: 'Sources juridiques', path: ROUTES.sources },
      { label: 'Pour qui ?', path: ROUTES.pourQui },
      { label: 'Tarifs', path: ROUTES.tarifs },
    ],
  },
  {
    title: 'Technique',
    links: [
      { label: 'Serveur MCP', path: `${ROUTES.fonctionnalites}#mcp` },
      { label: 'Contrat Légifrance', path: LINKS.legifranceContract, external: true },
      { label: 'Contrat JUDILIBRE', path: LINKS.judilibreContract, external: true },
    ],
  },
  {
    title: 'Ressources',
    links: [
      { label: 'Guides', path: `${ROUTES.ressources}?c=Guide` },
      { label: 'Actualités', path: `${ROUTES.ressources}?c=Actualité` },
      { label: 'Support', path: `${ROUTES.contact}?s=support` },
    ],
  },
  {
    title: 'Légal',
    links: [
      { label: 'Mentions légales', path: ROUTES.mentionsLegales },
      { label: 'Confidentialité', path: ROUTES.confidentialite },
      { label: 'Accessibilité', path: ROUTES.accessibilite },
    ],
  },
] as const;

/** Chiffres mesurés sur le dump complet DILA (docs/DATAMODEL.md). */
export const NUMBERS = [
  { value: '1 845 958', label: 'articles de codes et de textes', note: 'en vigueur et non en vigueur' },
  { value: '155 512', label: 'textes législatifs et réglementaires', note: 'lois, décrets, arrêtés, TNC' },
  { value: '219 804', label: 'décisions de justice', note: 'fonds CASS et CAPP, une sélection éditoriale' },
  { value: 'chaque soir', label: 'prise en compte des deltas DILA', note: 'import nocturne, sans interruption' },
] as const;

/** Les trois promesses, reprises en accueil et en page de contact. */
export const PILLARS = [
  {
    icon: 'spark',
    title: 'Pensé pour l’IA, et pour les humains',
    text: 'Un serveur MCP public expose sept outils en français à Claude, Cursor ou à votre agent. Le même moteur répond aux développeurs, aux avocats et aux étudiants.',
  },
  {
    icon: 'seal',
    title: 'La source officielle, rien d’autre',
    text: 'Les données viennent des archives ouvertes de la DILA (Légifrance) et de l’API JUDILIBRE de la Cour de cassation. Aucune réécriture, aucun résumé : le texte consolidé, avec ses versions.',
  },
  {
    icon: 'contract',
    title: 'Les choses sont claires',
    text: 'Optimisation de contexte pour les assistants IA : le service réalise une mise à disposition des données publiques optimisée pour les assistants IA.',
  },
] as const;
