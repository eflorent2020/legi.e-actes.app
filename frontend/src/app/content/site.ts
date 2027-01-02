import { ROUTES } from './routes';

/** La marque, les liens, les coordonnées : tout ce qui se change au lancement. */
export const SITE = {
  name: 'mcp.alex-app.fr',
  legalName: 'mcp.alex-app.fr par alex-app.fr',
  baseline: 'Le droit français, lu à la source par votre assistant.',
  domain: 'mcp.alex-app.fr',
  description:
    'Le serveur MCP d’alex-app.fr : votre assistant IA lit les codes, les lois et la jurisprudence à la source, dans leur version applicable, et cite ce qu’il a lu. Pour les avocats, depuis alex-app.fr ou depuis tout assistant compatible.',
} as const;

/** L’éditeur du site, tel qu’il doit paraître en application de l’article 19 de la LCEN. */
export const EDITOR = {
  name: 'Maître Isabelle Rostaing-Tayard',
  profession: 'avocat au Barreau de Lyon (toque 1919), exerçant à titre individuel',
  address: '123 rue Garibaldi, 69006 Lyon',
  email: 'contact@alex-app.fr',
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

/**
 * Les garanties de l'hébergeur, affichées en tête du pied de page. Ce sont celles
 * de Scaleway, pas celles du service : le libellé le dit. Logos servis par le site
 * (aucun CDN tiers), chacun renvoie à la preuve sur le Trust Center de Scaleway.
 */
const TRUST = 'https://security.scaleway.com/';
export const HOST_TRUST = {
  center: TRUST,
  /** Notre accord de traitement, publié sur www.alex-app.fr : il couvre le service MCP et renvoie au DPA Scaleway. */
  dpa: 'https://www.alex-app.fr/ressources/accord-de-traitement-des-donnees',
  documents: `${TRUST}?itemName=documents&source=click`,
  badges: [
    {
      label: 'RGPD',
      detail: 'Règlement (UE) 2016/679',
      pending: false,
      src: '/hebergement/rgpd.svg',
      width: 101,
      height: 128,
      href: `${TRUST}?itemUid=45220873-6e51-4dbb-b1b1-37d66ee9ef95&source=click`,
    },
    {
      label: 'ISO/IEC 27001',
      detail: 'Sécurité de l’information',
      pending: false,
      src: '/hebergement/iso.webp',
      width: 128,
      height: 128,
      href: `${TRUST}?itemUid=1fed9faa-4a87-427c-9a95-96b4d6bf66b7&source=click`,
    },
    {
      label: 'HDS',
      detail: 'Données de santé',
      pending: false,
      src: '/hebergement/hds.webp',
      width: 132,
      height: 128,
      href: `${TRUST}?itemUid=6ed037bc-4346-4495-9926-ea21b4c194f7&source=click`,
    },
    {
      label: 'SecNumCloud',
      detail: 'Qualification ANSSI en cours',
      pending: true,
      src: '/hebergement/secnumcloud.webp',
      width: 265,
      height: 128,
      href: `${TRUST}?itemUid=4e7b2935-9412-42e1-a523-fe4f3eb9db3a&source=click`,
    },
  ],
} as const;

/** La licence du code source, rappelée en pied de page avec le lien vers le dépôt. */
export const LICENSE = {
  name: 'GNU AGPL v3',
  url: 'https://www.gnu.org/licenses/agpl-3.0.fr.html',
  logo: '/licence/agplv3.png',
} as const;

/** Les URL du service : le site est sur `mcp.alex-app.fr`, l'API reste sur `api.mcp.alex-app.fr`. */
export const LINKS = {
  api: 'https://api.mcp.alex-app.fr',
  legifranceContract: 'https://api.mcp.alex-app.fr/legifrance-v2.json',
  judilibreContract: 'https://api.mcp.alex-app.fr/judilibre.json',
  mcp: 'https://mcp.alex-app.fr/mcp',
  readiness: '/healthz/readiness',
  app: 'https://mcp.alex-app.fr/app',
  code: 'https://github.com/eflorent2020/legi.e-actes.app',
  /** Le plugin Obsidian pour cabinets d’avocats, qui branche son assistant sur ce serveur. */
  alex: 'https://www.alex-app.fr',
  mail: {
    contact: 'contact@alex-app.fr',
    privacy: 'dpo@alex-app.fr',
  },
} as const;

/** Navigation principale — cinq entrées, sans appel à l'action dans l'en-tête. */
export const NAV = [
  { label: 'Le serveur MCP', path: ROUTES.fonctionnalites },
  { label: 'Sources', path: ROUTES.sources },
  { label: 'Pour qui ?', path: ROUTES.pourQui },
  { label: 'Tarifs', path: ROUTES.tarifs },
  { label: 'Ressources', path: ROUTES.ressources },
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
      { label: 'alex-app.fr pour Obsidian', path: LINKS.alex, external: true },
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
      { label: 'Support', path: `mailto:${LINKS.mail.contact}` },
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

/** Chiffres mesurés en production (docs/STATS.md) : repli statique, rafraîchi au navigateur par GET /stats. */
export const NUMBERS = [
  { value: '1 856 641', label: 'articles de codes et de textes', note: 'avec toutes leurs versions' },
  { value: '156 751', label: 'lois, ordonnances, décrets, arrêtés', note: 'textes consolidés de Légifrance' },
  { value: '219 804', label: 'arrêts sélectionnés', note: 'Cour de cassation et cours d’appel' },
  { value: '2 304 623', label: 'décisions dans Judilibre', note: 'interrogée en direct' },
] as const;

/** Les trois promesses, reprises en accueil. */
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
