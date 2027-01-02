/**
 * Les routes du site, dans un module sans Angular : `vite.config.ts` l'importe pour
 * la liste de pré-rendu et le sitemap, les pages l'utilisent pour la navigation.
 *
 * Arborescence (voir `docs/FRONTEND.md`) :
 *   /                     Accueil — acquisition
 *   /fonctionnalites      Ce que fait le produit — présentation et conversion
 *   /sources              Légifrance, Judilibre, BODACC — la donnée
 *   /pour-qui             Avocats, juristes, étudiants, éditeurs
 *   /tarifs               Offres et abonnements
 *   /ressources           Guides et actualités (contus markdown, pré-rendus)
 *   /licence              Licence AGPLv3 du code source : texte intégral + LICENSE.md téléchargeable
 *   /mentions-legales /confidentialite /accessibilite
 */

export const SITE_URL = 'https://mcp.alex-app.fr';

export const ROUTES = {
  accueil: '/',
  fonctionnalites: '/fonctionnalites',
  sources: '/sources',
  pourQui: '/pour-qui',
  tarifs: '/tarifs',
  ressources: '/ressources',
  licence: '/licence',
  mentionsLegales: '/mentions-legales',
  confidentialite: '/confidentialite',
  accessibilite: '/accessibilite',
} as const;

/** Les ressources écrites en markdown (`src/content/ressources/<slug>.md`). */
export const RESSOURCES = [
  { slug: 'l-ingenierie-de-contexte-pour-les-avocats', categorie: 'Guide', date: '2026-12-21' },
  { slug: 'connecter-un-assistant-ia-au-droit-francais', categorie: 'Guide', date: '2026-12-21' },
  { slug: 'version-d-un-article-a-une-date-donnee', categorie: 'Guide', date: '2026-12-12' },
  { slug: 'rechercher-une-jurisprudence-avec-judilibre', categorie: 'Guide', date: '2026-12-05' },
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
  ROUTES.licence,
  ROUTES.mentionsLegales,
  ROUTES.confidentialite,
  ROUTES.accessibilite,
  '/404',
  ...RESSOURCES.map((r) => `${ROUTES.ressources}/${r.slug}`),
];
