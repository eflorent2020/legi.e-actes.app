import { ROUTES } from './routes';

/** La marque, les liens, les coordonnées : tout ce qui se change au lancement. */
export const SITE = {
  name: 'mcp.e-actes.app',
  legalName: 'mcp.e-actes.app par e-actes',
  baseline: 'Le droit français, lu à la source par votre assistant.',
  domain: 'mcp.e-actes.app',
  description:
    'Le serveur MCP d’e-actes.app : votre assistant IA lit les codes, les lois et la jurisprudence à la source, dans leur version applicable, et cite ce qu’il a lu. Pour les avocats, depuis e-actes.app ou depuis tout assistant compatible.',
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
  /** Le plugin Obsidian pour cabinets d’avocats, qui branche son assistant sur ce serveur. */
  eactes: 'https://www.e-actes.app',
  mail: {
    contact: 'contact@e-actes.app',
    support: 'support@e-actes.app',
    privacy: 'dpo@e-actes.app',
  },
} as const;

/** Navigation principale — six entrées, sans appel à l'action dans l'en-tête. */
export const NAV = [
  { label: 'Le serveur MCP', path: ROUTES.fonctionnalites },
  { label: 'Sources', path: ROUTES.sources },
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
      { label: 'Le serveur MCP', path: ROUTES.fonctionnalites },
      { label: 'Sources', path: ROUTES.sources },
      { label: 'Pour qui ?', path: ROUTES.pourQui },
      { label: 'Tarifs', path: ROUTES.tarifs },
      { label: 'e-actes.app pour Obsidian', path: LINKS.eactes, external: true },
    ],
  },
  {
    title: 'Développeurs',
    links: [
      { label: 'Les outils MCP', path: `${ROUTES.fonctionnalites}#mcp` },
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

/** Chiffres mesurés sur le dump complet DILA (docs/DATAMODEL.md) et annoncés par Judilibre. */
export const NUMBERS = [
  { value: '1 845 958', label: 'articles de codes et de textes', note: 'avec toutes leurs versions' },
  { value: '155 512', label: 'lois, ordonnances, décrets, arrêtés', note: 'textes consolidés de Légifrance' },
  { value: '219 804', label: 'arrêts sélectionnés', note: 'Cour de cassation et cours d’appel' },
  { value: '1 300 000', label: 'décisions dans Judilibre', note: 'interrogée en direct' },
] as const;

/** Les trois promesses, reprises en accueil et en page de contact. */
export const PILLARS = [
  {
    icon: 'book-open',
    title: 'L’assistant lit avant de répondre',
    text: 'Branché sur ce serveur, votre assistant ne cite plus le droit de mémoire : il va lire l’article ou la décision, puis vous répond avec sa référence.',
  },
  {
    icon: 'seal',
    title: 'La source officielle, à la bonne date',
    text: 'Les textes consolidés de Légifrance et les décisions de Judilibre, sans réécriture ni résumé. Chaque article dans sa version applicable au jour des faits.',
  },
  {
    icon: 'target',
    title: 'Du contexte, pas du bruit',
    text: 'Des réponses taillées pour un assistant : la bonne version, le bon passage, la référence en tête. Il lit ce qu’il faut, rien de plus, et vous pouvez vérifier.',
  },
] as const;
