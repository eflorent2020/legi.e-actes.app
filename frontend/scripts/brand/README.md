# Usine à marque

La gemme facettée de **mcp.alex-app.fr** est dérivée de l'image de référence
(`image (3).jpg`, un cristal d'obsidienne sur fond noir) : l'enveloppe convexe a
été extraite de l'image, simplifiée en un hexagone allongé (pointe haute, deux
épaules de chaque côté, pointe basse), puis les facettes ont été redessinées au
trait — couronne à table, ceinture à mi-hauteur, pavillon en chevrons, lumière
venant du haut gauche. La palette vient de l'image (`#9d8bc0 → #654796 →
#4d3970 → #2c1e46`) ; la version favicon est plus vive (`#8b5cf6`) pour rester
lisible à 16 px.

## Régénérer

```bash
# depuis frontend/ — dépendances : python3, Google Chrome, ImageMagick
bash scripts/brand/build-assets.sh
```

1. `gen.py` écrit les SVG sources dans `public/` et `public/brand/` :
   `logo.svg` (gemme complète), `favicon.svg` (simplifiée), `mask-icon.svg`
   (silhouette unie, Safari), `app-icon.svg` (tuile arrondie), `icon-tile.svg`
   (tuile pleine), `icon-maskable.svg` (zone de sécurité PWA), `og.svg`
   (1200×630).
2. `build-assets.sh` rasterise via Chrome headless : `favicon.ico` (16/32/48),
   `brand/favicon.png` (64), `brand/apple-touch-icon.png` (180),
   `brand/icon-{192,512}.png`, `brand/icon-maskable-512.png`, `brand/og.png`
   (Inter est chargée depuis `node_modules` pour le rendu de l'og-image).

Les PNG sont commis dans le dépôt : la CI et l'image Docker n'ont besoin ni de
Chrome ni d'ImageMagick.

## Géométrie (viewBox 512)

| Point | Coordonnées | Rôle |
|---|---|---|
| T | 256, 20 | pointe haute |
| UR / UL | 410, 150 / 102, 150 | épaules hautes |
| LR / LL | 410, 338 / 102, 338 | épaules basses |
| B | 256, 478 | pointe basse |
| ceinture | y = 292 | ligne de facettes horizontale |
| table | y = 182, x 172→340 | facette de couronne |
| apex | 256, 334 | convergence des chevrons du pavillon |