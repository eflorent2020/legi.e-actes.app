# syntax=docker/dockerfile:1
# alex-mcp-web : le site AnalogJS, pré-rendu en HTML statique, servi par Caddy.
# Build : docker build -t alex-mcp-web frontend/
# Sortie attendue : dist/analog/public (une page pré-rendue par dossier, /404/index.html, sitemap.xml).
FROM node:24.24.0-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
# `npm run build` = vite build (client + serveur SSR + pré-rendu) puis scripts/postbuild.mjs,
# qui assemble le sitemap dans le site servi et vérifie que chaque page est réellement rendue.
RUN --mount=type=cache,target=/root/.npm npm run build

FROM caddy:2.11.9-alpine
COPY Caddyfile /etc/caddy/Caddyfile
COPY auth.caddy /etc/caddy/auth.caddy
COPY --from=build /src/dist/analog/public /srv
ENV API_URL=http://localhost:8090
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --retries=3 CMD wget -qO- http://127.0.0.1:8080/healthz || exit 1
