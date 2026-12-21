/**
 * Les routes du site, dans un module sans Angular : `vite.config.ts` l'importe pour
 * la liste de pré-rendu et le sitemap, les pages l'utilisent pour la navigation.
 *
 * Arborescence (voir `docs/FRONTEND.md`) :
 *   /                     Accueil — acquisition
 *   /fonctionnalites      Ce que fait le produit — présentation et conversion
 *   /sources              Légifrance et Judilibre — la donnée
 *   /pour-qui             Avocats, juristes, étudiants, développeurs
 *   /tarifs               Offres et abonnements
 *   /ressources           Guides et actualités (contus markdown, pré-rendus)
 *   /contact              Support, devis et signalement d'erreur
 *   /mentions-legales /confidentialite /accessibilite
 */

export const SITE_URL = 'https://mcp.e-actes.app';

export const ROUTES = {
  accueil: '/',
  fonctionnalites: '/fonctionnalites',
  sources: '/sources',
  pourQui: '/pour-qui',
  tarifs: '/tarifs',
  ressources: '/ressources',
  contact: '/contact',
  mentionsLegales: '/mentions-legales',
  confidentialite: '/confidentialite',
  accessibilite: '/accessibilite',
} as const;

/** Les ressources écrites en markdown (`src/content/ressources/<slug>.md`). */
export const RESSOURCES = [
  { slug: 'connecter-un-assistant-ia-au-droit-francais', categorie: 'Guide', date: '2026-12-18' },
  { slug: 'version-d-un-article-a-une-date-donnee', categorie: 'Guide', date: '2026-12-12' },
  { slug: 'rechercher-une-jurisprudence-avec-judilibre', categorie: 'Guide', date: '2026-12-05' },
  { slug: 'le-serveur-mcp-est-public', categorie: 'Actualité', date: '2026-12-20' },
  { slug: 'import-du-fond-cass', categorie: 'Actualité', date: '2026-12-15' },
] as const;

/**
 * Chemins pré-rendus : tout le site, y compris les fiches de ressources et la 404.
 * Tableau résolu — la configuration de Nitro est sérialisée, une fonction n'y survit pas.
 */
export const PRERENDER_ROUTES: string[] = [
  ROUTES.accueil,
  ROUTES.fonctionnalites,
  ROUTES.sources,
  ROUTES.pourQui,
  ROUTES.tarifs,
  ROUTES.ressources,
  ROUTES.contact,
  ROUTES.mentionsLegales,
  ROUTES.confidentialite,
  ROUTES.accessibilite,
  '/404',
  ...RESSOURCES.map((r) => `${ROUTES.ressources}/${r.slug}`),
];
