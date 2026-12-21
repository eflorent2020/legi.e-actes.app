/// <reference types="vitest" />

import { defineConfig } from 'vite';
import analog from '@analogjs/platform';
import angular from '@analogjs/vite-plugin-angular';
import nitro from '@analogjs/vite-plugin-nitro';

import { PRERENDER_ROUTES, SITE_URL } from './src/app/content/routes.ts';

// https://vitejs.dev/config/
export default defineConfig(({ mode }) => ({
  build: {
    target: ['es2020'],
  },
  resolve: {
    mainFields: ['module'],
  },
  plugins: [
    // Routes par fichiers, contenu markdown, coloration Prism.
    analog({
      content: {
        highlighter: 'prism',
      },
    }),
    angular(),
    // SSR et pré-rendu : c'est Nitro qui les fait. Sans ce plugin, `vite build` ne produit que
    // le client — la sortie attendue par le Dockerfile est `dist/analog/public`.
    //
    // Attention : ici `routes` doit être un tableau résolu, pas une fonction (Nitro sérialise sa
    // configuration ; une fonction y devient une chaîne qu'il tente d'interpréter comme une URL).
    nitro({
      ssr: true,
      static: true,
      prerender: {
        routes: PRERENDER_ROUTES,
        sitemap: { host: SITE_URL },
      },
    }),
  ],
  test: {
    globals: true,
    environment: 'jsdom',
    setupFiles: ['src/test-setup.ts'],
    include: ['**/*.spec.ts'],
    reporters: ['default'],
  },
  define: {
    'import.meta.vitest': mode !== 'production',
  },
}));
