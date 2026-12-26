// postbuild — après `vite build` : on complète le site pré-rendu, puis on le vérifie.
//
// Sortie attendue par le Dockerfile et par Caddy : `dist/analog/public/`, un répertoire de fichiers
// statiques — une page pré-rendue par dossier (`/tarifs/index.html`), `/404/index.html` pour les
// erreurs, `sitemap.xml` et `robots.txt` à la racine.
//
// Échec ici = build cassé : la CI (`npm run build`) tombe maintenant plutôt qu'en production.

import { existsSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const site = join(root, 'dist/analog/public');
const SITE_URL = 'https://mcp.alex-app.fr';
const failures = [];

if (!existsSync(site)) {
  console.error('[postbuild] pas de sortie de pré-rendu : dist/analog/public est absent.');
  process.exit(1);
}

/** Tous les fichiers sous `dir`, chemins absolus. */
function walk(dir) {
  const out = [];
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const file = join(dir, entry.name);
    if (entry.isDirectory()) out.push(...walk(file));
    else if (entry.isFile()) out.push(file);
  }
  return out;
}

const files = walk(site);
const routes = files
  .filter((file) => file.endsWith('index.html'))
  .map((file) => {
    const from = relative(site, file).replace(/\\/g, '/');
    return '/' + from.replace(/\/?index\.html$/, '');
  })
  .map((route) => (route === '//' ? '/' : route === '/' ? '/' : route.replace(/\/$/, '')))
  .sort();

// --- 1. sitemap ---------------------------------------------------------------
// Généré ici, à partir des pages réellement écrites : pas de liste à maintenir deux fois, et le
// dossier servi reste la seule source de vérité. (Nitro écrit son propre sitemap à côté du build
// client, pas dans `dist/analog/public`.)
const priority = (route) => {
  if (route === '/') return '1.0';
  if (['/fonctionnalites', '/sources', '/tarifs'].includes(route)) return '0.9';
  if (route === '/contact') return '0.8';
  if (route.startsWith('/ressources')) return '0.7';
  return '0.5';
};

const sitemap = [
  '<?xml version="1.0" encoding="UTF-8"?>',
  '<!-- Généré par frontend/scripts/postbuild.mjs à partir des pages pré-rendues. -->',
  '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">',
  ...routes
    .filter((route) => route !== '/404')
    .map(
      (route) =>
        `  <url><loc>${SITE_URL}${route === '/' ? '/' : route}</loc>` +
        `<changefreq>monthly</changefreq><priority>${priority(route)}</priority></url>`,
    ),
  '</urlset>',
  '',
].join('\n');
writeFileSync(join(site, 'sitemap.xml'), sitemap, 'utf8');

// --- 2. chaque page doit être réellement rendue -------------------------------
let html = 0;
let bytes = 0;
for (const file of files) {
  if (!file.endsWith('index.html')) continue;
  const route = routes.find((candidate) => {
    const dir = candidate === '/' ? site : join(site, candidate.slice(1));
    return file === join(dir, 'index.html');
  });
  let text = readFileSync(file, 'utf8');

  // Canonical + og:url par route : le gabarit index.html pointe vers l'accueil ; sans cette
  // réécriture, Google traiterait toutes les pages comme des doublons de l'accueil. Les URLs du
  // sitemap (sans slash final) et les 301 de Caddy s'alignent sur cette forme canonique.
  if (route) {
    const canonical = `${SITE_URL}${route === '/' ? '/' : route}`;
    if (route === '/404') {
      text = text.replace(/<link rel="canonical"[^>]*>\s*/, '');
    } else {
      text = text
        .replace(/(<link rel="canonical" href=")[^"]*(")/, `$1${canonical}$2`)
        .replace(/(<meta property="og:url" content=")[^"]*(")/, `$1${canonical}$2`);
    }
    writeFileSync(file, text, 'utf8');
  }

  html += 1;
  bytes += statSync(file).size;

  if (!text.includes('<app-root')) {
    failures.push(`${route} : pas de <app-root> (attendu par scripts/ci_smoke.sh).`);
  }
  if (!/<h1[^>]*>[\s\S]{4,}<\/h1>/.test(text)) {
    failures.push(`${route} : aucun <h1> rendu — composants non déclarés dans imports[], ou page vide.`);
  }
  if (/(undefined|NaN)/.test(text)) {
    failures.push(`${route} : « undefined » ou « NaN » dans le HTML rendu.`);
  }
  const skipHero = route === '/' || route === '/404' || route.startsWith('/ressources/');
  if (route && !skipHero && !text.includes('page-hero')) {
    // Les pages intérieures commencent par alex-mcp-page-hero : absent = composants non déclarés
    // dans imports[] (Angular rend alors la balise comme élément inconnu, sans son gabarit).
    failures.push(`${route} : pas de .page-hero rendu (imports[] du @Component ?).`);
  }
}

// --- 3. fichiers attendus à la racine ----------------------------------------
for (const required of ['favicon.ico', 'robots.txt', 'sitemap.xml']) {
  if (!existsSync(join(site, required))) {
    failures.push(`${required} absent du site servi (source : frontend/public/).`);
  }
}

if (failures.length) {
  console.error(`[postbuild] ${failures.length} problème(s) :`);
  for (const failure of failures) console.error('  - ' + failure);
  process.exit(1);
}

console.log(
  `[postbuild] ${html} pages pré-rendues, ${(bytes / 1024).toFixed(0)} Ko de HTML, ${routes.length} URLs au sitemap — dist/analog/public prêt à servir.`,
);
