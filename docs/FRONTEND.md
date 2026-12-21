# Frontend — le site public mcp.e-actes.app

Le site qui présente le serveur MCP aux avocats : ce que leur assistant IA peut lire (Légifrance,
Judilibre), les sources, les offres, les guides. **AnalogJS 3 + Angular 22**, pré-rendu en pages statiques,
servi par Caddy (aucun serveur Node en production).

```bash
npm start          # vite, serveur de développement
npm run build      # vite build + scripts/postbuild.mjs → dist/analog/public (pages + sitemap)
npx vitest run     # tests (jsdom)
```

## Pages

| Route | Rôle |
|---|---|
| `/` | Accueil : la promesse, ce que l'assistant peut faire, les sources, le lien avec e-actes.app |
| `/fonctionnalites` | **Le serveur MCP** (`#mcp`) : ce qu'il apporte, les sept outils et leur statut |
| `/sources` | Inventaire (`#corpora-h`), puis une fiche par source (`#judilibre`, `#legi`, `#cass`, `#capp`) |
| `/pour-qui` | Avocats, juristes, étudiants, éditeurs (`#avocats`…), offre conseillée par profil |
| `/tarifs` | Découverte (compte gratuit, 3 mois) et Cabinet, FAQ de facturation |
| `/ressources`, `/ressources/<slug>` | Guides et actualités en Markdown (`src/content/ressources/`) |
| `/contact` | Accès, aide au branchement, devis, erreur de donnée (`?s=support\|devis\|correction\|autre`) |
| `/mentions-legales`, `/confidentialite`, `/accessibilite` | Légal |
| `/404` | Page introuvable pré-rendue |

**Toute nouvelle page ou ressource** s'ajoute dans [`content/routes.ts`](../frontend/src/app/content/routes.ts)
(`ROUTES`, `RESSOURCES`), sinon elle n'est pas pré-rendue.

## Ligne éditoriale

- **On parle à des avocats.** Pas de `curl`, de champ d'API ni de code HTTP dans les pages : on dit ce que
  l'assistant lit et comment vérifier. Le technique se limite aux contrats OpenAPI cités pour les éditeurs.
- **Trois idées, partout les mêmes** : l'assistant lit la source avant de répondre (ingénierie de contexte :
  la bonne source, la bonne date, la bonne taille, une référence) ; seules des questions de droit partent
  vers le serveur, qui ne les stocke pas et ne garde que le volume d'utilisation (code ouvert, vérifiable) ;
  mcp.e-actes.app est la source juridique d'e-actes.app, qui fait travailler l'assistant sur un dossier
  anonymisé.
- **L'accès passe par un compte e-actes.app** et sa clé d'accès.
- **Honnête** : ce qui n'existe pas encore est dit (« à venir »), les limites des sources sont écrites, pas de
  superlatif invérifiable. Les chiffres viennent de [`DATAMODEL.md`](DATAMODEL.md).
- Typographie française : `’`, `« »`, espaces insécables avant `? ! :` quand elles sont visibles.

## Code

```
frontend/src/
├── app/content/   # les textes : site, features, sources, audiences, plans, faq, routes (sans Angular)
├── app/pages/     # une route par *.page.ts (export default, OnPush, routeMeta)
├── app/ui/        # composants partagés (en-tête, pied, héros, cartes, FAQ, maquette console…)
├── content/ressources/   # guides et actualités (*.md, frontmatter)
└── styles/        # base, layout, components, prose : CSS sans framework, jetons --*
```

- La prose vit dans `app/content/` quand elle est réutilisée ; un texte propre à une page reste dans son gabarit.
- Une adresse interne venant d'une donnée passe par `parseLink()` (`ui/link.ts`) : `routerLink` n'interprète
  ni `#` ni `?`. Le smoke CI (`scripts/ci_smoke.sh`) refuse un `href` contenant `%23` ou `%3F`.
- Tout accès à `window`, `document` ou au réseau se fait dans `afterNextRender` (pré-rendu).
- Direction artistique : celle d'obsidian.md (nuit violacée, accent améthyste, Inter auto-hébergée). Marque
  et icônes : `public/brand/`.

## Intégration

- Le conteneur `legi-web` sert les pages pré-rendues et un `/config.json` (`API_URL`) que lit la sonde d'état
  (`ApiStatus`). L'arête Caddy route `/mcp*` vers l'API ([`deploy/caddy/mcp.caddy`](../deploy/caddy/mcp.caddy)).
- CI : `npm ci`, tests, build (`.github/workflows/ci.yaml`), puis le smoke de l'image (`scripts/ci_smoke.sh`).

## Tests

Règle de [`AGENT.md`](../AGENT.md) : une fonction n'a de tests que si sa complexité cognitive (`bin/cccc`)
dépasse 5, ou si elle contient une expression rationnelle. Aujourd'hui : `parseLink` (`ui/ui.spec.ts`) et les
paliers de `/pour-qui` (`pages/pour-qui.spec.ts`).

## Reste à faire

- [ ] Forme définitive des offres (les prix de `plans.ts` sont des prix de lancement, affichés comme tels).
- [ ] Mise en page : les tableaux des ressources débordent à 375 px (la grille `.article` s'élargit au tableau).
