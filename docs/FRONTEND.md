# Frontend — le site public mcp.e-actes.app

Le site vitrine (acquisition, présentation, tarifs, ressources, contact) et la porte d'entrée de
l'application. **AnalogJS 3 + Angular 22**, build statique pré-rendu, servi par Caddy : aucun serveur
Node en production.

Adresse publique : **https://mcp.e-actes.app** (l'ancienne adresse, la marque « Légi » sur
`legi.e-actes.app`, ne sert plus que la redirection 301 — `/mcp*` y répond encore). L'API reste
`https://api.legi.e-actes.app`.

```bash
npm start          # vite, http://localhost:5173
npm run build      # vite build → dist/analog/public (HTML pré-rendu) + dist/analog/server
npm test           # vitest (jsdom)
npm run preview    # serveur de preview du build
```

## Arborescence du site

| Page | Route | Rôle |
|---|---|---|
| Accueil | `/` | Acquisition : promesse, preuve, appel à l'action |
| Fonctionnalités | `/fonctionnalites` | **Le serveur MCP** : un seul bloc (`#mcp`), ses sept outils avec leur statut, la configuration et l'appel JSON-RPC |
| Sources juridiques | `/sources` | Inventaire des corpus servis et à venir (`#corpora-h`), puis Légifrance (LEGI), CASS, CAPP, Judilibre : couverture, fraîcheur, limites (`#legi`, `#cass`, `#capp`, `#judilibre`) |
| Pour qui ? | `/pour-qui` | Avocats, juristes, étudiants, développeurs, assistants IA (`#avocats`, …) |
| Tarifs | `/tarifs` | Les offres, la FAQ de facturation |
| Ressources | `/ressources`, `/ressources/<slug>` | Guides et actualités, écrits en markdown |
| Contact | `/contact` | Support, devis, erreurs de donnée (`?s=support|devis|correction|autre`) |
| Légal | `/mentions-legales`, `/confidentialite`, `/accessibilite` | Mentions, RGPD, conformité RGAA visée |
| Introuvable | `*` | Page 404 pré-rendue sous `/404` |

La liste des routes pré-rendues vit dans [`src/app/content/routes.ts`](../frontend/src/app/content/routes.ts) —
c'est le même fichier qui alimente la navigation, le pied de page et le sitemap. **Une page nouvelle
doit y être ajoutée**, sinon elle n'apparaît pas dans le build statique.

L'en-tête porte six entrées, les six pages du site. Le serveur MCP s'entre depuis le plan du site en
pied de page (`Serveur MCP` → `/fonctionnalites#mcp`), l'accueil et la page Fonctionnalités : la
navigation principale n'a pas vocation à pointer des ancres.

## Structure du code

```
frontend/
├── index.html                 # le document : métadotypes, langues, styles globaux
├── vite.config.ts             # analog({ ssr, static, prerender, content }) + angular()
├── angular.json               # builders @analogjs/platform (ng build, ng test)
├── src/
│   ├── styles.css             # point d'entrée : polices, thème Prism, partials
│   ├── styles/
│   │   ├── base.css           # jetons de design, réinitialisation, typographie
│   │   ├── layout.css         # conteneurs, sections, grilles, bandes
│   │   ├── components.css     # boutons, cartes, en-tête, pied, maquette, plans, FAQ
│   │   └── prose.css          # contenu markdown + coloration Prism
│   ├── content/ressources/    # guides et actualités (*.md, frontmatter)
│   ├── main.ts / main.server.ts
│   └── app/
│       ├── app.ts, app.config.ts, app.config.server.ts
│       ├── pages/             # une route par fichier *.page.ts (export default)
│       ├── ui/                # composants partagés
│       └── content/           # les données du site (aucun import Angular)
```

## Conventions

- **Pages** : fichiers `src/app/pages/<chemin>.page.ts`, composant **exporté par défaut**,
  `ChangeDetectionStrategy.OnPush`, `routeMeta` exporté (titre, description, Open Graph, JSON-LD).
- **Données, pas de prose dans les gabarits** : tout ce qui s'écrit se place dans `src/app/content/`
  (`site.ts`, `features.ts`, `sources.ts`, `audiences.ts`, `plans.ts`, `faq.ts`). Ces modules sont des
  constantes typées, lisibles par le build (`vite.config.ts` importe `routes.ts`).
- **La page Fonctionnalités est le serveur MCP** : le gabarit affiche `FEATURE_GROUPS` dans l'ordre du
  tableau (`features.ts`) — un seul groupe aujourd'hui, marqué `flagship` (encadré, pastilles, liste des
  sept outils avec leur statut, configuration `.mcp.json`, appel JSON-RPC). Les opérations API n'y sont
  plus documentées.
- **Les sources sont sur `/sources`, pas sur `/fonctionnalites`** : `CORPORA_SERVED` et `CORPORA_NEXT`
  (`content/sources.ts`) alimentent le tableau KISS en tête de la page Sources — corpus, ce que ça
  contient, comment on l'atteint. Une ligne à venir est soit *au contrat* (donc 501 tant que l'opération
  n'est pas ouverte), soit *hors contrat* (une autre source publique à brancher). Les cartes
  d'accueil qui promettaient les groupes API pointent désormais ces fiches (`/sources#legi`,
  `#judilibre`), comme l'appel à l'action de l'offre Découverte.
- **Sections nommées** : une `<section aria-labelledby="x">` suppose un titre portant `id="x"` —
  pour un titre rendu par `legi-section-head`, c'est l'input `headingId="x"`.
- **Composés partagés** (`src/app/ui/`) : `LegiIcon`, `SiteHeader`, `SiteFooter`, `PageHero`,
  `SectionHead`, `MiniCard`, `CodeBlock`, `FaqList`, `PlanCard`, `ConsoleMock`, `ApiStatus`.
- **Rendu serveur** : le site est pré-rendu. Tout ce qui touche `window`, `document`, `localStorage`
  ou un appel réseau du navigateur doit être placé dans `afterNextRender` (voir `SiteHeader`,
  `ApiStatus`). Aucun état dans le constructeur.
- **Adresses internes** : `routerLink` n'interprète ni `#` ni `?` — une adresse brute part encodée
  (`/fonctionnalites%23mcp`) et sa cible échoue. Toute adresse venant d'une donnée passe par
  `parseLink()` ([`ui/link.ts`](../frontend/src/app/ui/link.ts)), qui rend route, fragment et
  paramètres séparés. `ui.spec.ts` teste `parseLink` (ancre, requête, URL externe) ; le fumet CI
  (`scripts/ci_smoke.sh`) refuse un `href` contenant `%23` ou `%3F` dans la page servie et vérifie
  les ancres promises d'une page à l'autre.
- **Styles** : CSS vanilla (pas de préprocesseur), classes BEM plates, jetons `--*` définis dans
  `styles/base.css`. Les polices sont auto-hébergées (`@fontsource-variable/*`), aucun CDN, aucun cookie.
- **Direction artistique** : le look & feel d'[obsidian.md](https://obsidian.md) — nuit violacée
  (`--paper: #0b0914`), accent améthyste (`--brand: #a882ff`, boutons `#7c3aed`), **Inter partout**
  (titres compris, `--font-display` alias de `--font-sans`), grain SVG (`--grain`) et halos radiaux sur
  les bandes sombres. La palette de code est celle d'Obsidian (rose, vert, jaune, cyan, orange).
- **Marque** : la gemme facettée (`public/brand/logo.svg`, viewBox 512) est dérivée de l'image de
  référence — hexagone allongé, couronne à table, ceinture, pavillon en chevrons, lumière venant du
  haut gauche. Déclinaisons dans `public/` : `favicon.svg` + `favicon.ico` (16/32/48),
  `brand/apple-touch-icon.png` (180), `brand/icon-{192,512}.png`, `brand/icon-maskable-512.png`,
  `brand/mask-icon.svg` (onglet épinglé Safari), `brand/app-icon.svg` (tuile arrondie),
  `brand/og.{svg,png}` (1200×630) et `site.webmanifest`. Les SVG sont la source ; les PNG sont
  rasterisés via Chrome headless (voir `.tmp/brand/gen.py` dans l'historique de la refonte).
- **Français** : typographie soignée (`’`, `« »` avec espace insécable quand c'est visible), pas de
  superlatif invérifiable. Les chiffres viennent de `docs/DATAMODEL.md` ; les réserves (bêta,
  opérations non servies) sont affichées, pas cachées.

## Complexité et tests (cccc)

`cccc` est installé localement dans ce projet : `bin/cccc`, binaire précompilé des
[releases GitHub](https://github.com/moznion/cccc/releases) (v1.10.2, `x86_64-unknown-linux-musl`,
somme de contrôle vérifiée à l'installation). `bin/` est ignoré par git — sur une autre machine,
réinstaller ainsi :

```bash
mkdir -p bin && cd bin
base=https://github.com/moznion/cccc/releases/download/v1.10.2
curl -sSLO "$base/cccc-v1.10.2-x86_64-unknown-linux-musl.tar.gz" \
           -O "$base/cccc-v1.10.2-x86_64-unknown-linux-musl.sha256"
sha256sum -c cccc-v1.10.2-x86_64-unknown-linux-musl.sha256
tar xzf cccc-v1.10.2-x86_64-unknown-linux-musl.tar.gz && rm -f *.tar.gz *.sha256
```

```bash
./bin/cccc frontend/src --lang ts --format table    # par fonction, lisible
./bin/cccc frontend/src --lang ts --format simple   # une ligne par fonction, pour les agents
./bin/cccc frontend/src --lang ts                   # JSON (défaut), pour scripter
```

**La règle** : c'est la colonne `Cognitive` qui décide s'il faut des tests.

- cognitive **> 5** → la fonction doit avoir des tests ;
- cognitive **≤ 5** → des tests seulement si la fonction contient une expression rationnelle.

Relevé du 21 décembre 2026, 60 fonctions dans `frontend/src` (hors tests) :

| Fonction | Cognitive | Tests |
|---|---|---|
| `pages/contact.page.ts` — `onSubmit` | 7 | à écrire |
| `pages/pour-qui.page.ts` — paliers (`volumes`) | 7 | `pages/pour-qui.spec.ts` |
| `ui/link.ts` — `parseLink` | 5, contient une regex | `ui/ui.spec.ts` |

En application de cette règle, les tests dont le sujet n'était ni une fonction au-dessus du seuil ni
une fonction à expression rationnelle ont été supprimés : invariants de données (`content.spec.ts`,
27 tests), balayages statiques du dépôt et rendu des composants du kit (`ui.spec.ts`, `blocks.spec.ts`,
10 tests), onglets de `/pour-qui` (3 tests). Les garde-fous qui ne dépendent pas de la complexité —
`href` encodé, ancres promises entre pages, pages pré-rendues — restent dans `scripts/ci_smoke.sh`.

## Intégration avec le reste du dépôt

- Le conteneur `legi-web` sert le répertoire pré-rendu et un `/config.json` généré depuis
  l'environnement (`API_URL`) : `ApiStatus` le lit pour sonder `${apiUrl}/healthz/readiness`.
- L'arête Caddy route `/mcp*` vers l'API, le reste vers `legi-web`, et redirige l'ancien hôte
  ([`deploy/caddy/mcp.caddy`](../deploy/caddy/mcp.caddy)).
- CI : `npm ci`, `npm test`, `npm run build` (`.github/workflows/ci.yaml`) ; l'image est fumée par
  [`scripts/ci_smoke.sh`](../scripts/ci_smoke.sh) — il attend `<app-root` dans la page et le repli
  SPA sur un lien profond.

## Reste à faire

- [x] Vraie image Open Graph (`/brand/og.png`) au format PNG, 1200×630 — gemme de marque sur nuit
      violacée, promesse et chiffres ; `og:image` corrigé dans `index.html` (pointait vers un fichier
      inexistant).
- [ ] Forme définitive des offres à l'ouverture des comptes (les prix de `plans.ts` sont des prix de
  lancement, signalés comme tels on-page).
- [x] Coordonnées de l'éditeur dans les mentions légales : `EDITOR` et `HOST` dans `content/site.ts`,
      affichés sur la page. Un test interdit désormais tout champ « à compléter » sur cette page.
- [ ] Mesure d'audience sans cookie (Plausible/Matomo auto-hébergés) — decision à prendre, rien n'est
  posé aujourd'hui.
- [ ] Passerelle `/app` : l'application de consultation (workspace) reste à construire. L'ouverture des
  comptes est annoncée sur la page Contact ; la sonde d'état de l'API vit sur la page d'accueil.
