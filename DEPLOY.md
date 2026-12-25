# Deployment (poney.pianoml.org)

The stack runs in `/opt/alex/alex_mcp` (Compose project `legi`) behind the host's shared edge Caddy, the same way as
the OCR API (`/opt/ocr`) and PianoML.

- **The edge is not ours.** `/opt/pianoml/edge/caddy/Caddyfile` (Ansible-managed by PianoML) ends with
  `import sites/*.caddy`. We only add `sites/mcp.caddy` (from `deploy/caddy/mcp.caddy`), then
  **`caddy validate` before `caddy reload`**: a broken site file blocks reloads for every site on the host.
- **No published ports** in production (`docker-compose.prod.yml`): published ports bypass the host
  firewall. `api` and `web` join the `pianoml-edge` network as `mcp-api` / `mcp-web`; `db` and `es` stay on
  the stack's private network (the edge network is flat and shared with other stacks).
- **Data on the host disk:** `/opt/alex/alex_mcp/data/postgres` and `/opt/alex/alex_mcp/data/elasticsearch` (bind mounts;
  the latter owned by uid 1000). Not covered by any host backup job yet.
- **Secrets:** `/opt/alex/alex_mcp/.env` (chmod 600), created once by `install.sh` with generated passwords.

## Install / update

Images come from GHCR (`ghcr.io/eflorent2020/mcp-api`, `ghcr.io/eflorent2020/mcp-web`, public; `legi-api` / `legi-web` until v0.7), built by
`.github/workflows/build.yaml`. One idempotent script, run as root on the host; it fetches the compose files
and the Caddy site from GitHub, so the host needs no source checkout:

```bash
# from the repository root
ssh root@poney.pianoml.org 'bash -s' < deploy/install.sh                         # follow :main
ssh root@poney.pianoml.org 'ALEX_MCP_IMAGE_TAG=1.0.0 bash -s' < deploy/install.sh    # pin a release
```

It checks prerequisites (edge hook, network, Caddy container, DNS of the names the site file serves — including
the old host it redirects from —, `vm.max_map_count`),
fetches `docker-compose.yml`, `docker-compose.prod.yml`, `deploy/caddy/mcp.caddy` at `ALEX_MCP_REF` (default
`main`), creates `.env` and the data directories once (later runs only rewrite `ALEX_MCP_API_IMAGE` /
`ALEX_MCP_WEB_IMAGE`), runs `docker compose pull && up -d --no-build`, waits for every service to be healthy,
installs the Caddy site (validate → reload, revert on failure) and checks both public URLs.
Then run the e2e workflow: `gh workflow run e2e.yaml --repo eflorent2020/legi.e-actes.app`.

Roll back by re-running with the previous `ALEX_MCP_IMAGE_TAG` (a release or `sha-<12>`). Migrations only move
forward: roll back across one only with a database backup.

### Domains

| Variable | Default | What it is |
|---|---|---|
| `ALEX_MCP_WEB_DOMAIN` | `mcp.alex-app.fr` | the public site, and the MCP URL `https://mcp.alex-app.fr/mcp` |
| `ALEX_MCP_API_DOMAIN` | `api.mcp.alex-app.fr` | the API host (`api.legi.e-actes.app` until v0.10.0, moved without redirect), every API path is there |
| `ALEX_MCP_CORS_ORIGINS` | `https://$ALEX_MCP_WEB_DOMAIN` (written by `install.sh`) | browser origins allowed to call the API; `application.yml` defaults to `http://localhost:4200` |

Since v0.8.0 the GHCR images and the edge aliases are `mcp-api` / `mcp-web` (Java package `fr.alex_app.mcp`,
artifact `mcp_application`). Since v0.9.0 the compose project is `alex_mcp` (containers `alex_mcp-api-1`…),
the stack lives in `/opt/alex/alex_mcp`, the variables are `ALEX_MCP_*` (`.env`, `install.sh`:
`ALEX_MCP_IMAGE_TAG`, `ALEX_MCP_REF`…) and the Spring properties `alex.alex_mcp.*`. Kept for the e-actes.app
API, which shares the Postgres instance: the private network `legi_default` and the alias `legi-db-1`
(docker-compose.prod.yml). The systemd units are `alex-mcp-sync.*`, `alex-mcp-autodeploy.*` and
`alex-mcp-judilibre-resume.*`; the repository keeps its name.
The site moved to `mcp.alex-app.fr` in v0.10.0, without redirect, and the API to `api.mcp.alex-app.fr` in v0.10.1: `mcp.e-actes.app`, `legi.e-actes.app` and `api.legi.e-actes.app`
are no longer served (the MCP token audience is now `https://mcp.alex-app.fr`, `ALEX_MCP_AUTH_RESOURCE`).

### Temporary private site (password gate)

There is no Apache in this stack (the site is served by Caddy), so an `.htaccess` would do nothing.
The equivalent is `frontend/auth.caddy` (`basic_auth`, bcrypt), baked into the web image at
`/etc/caddy/auth.caddy` and imported by `frontend/Caddyfile` only when `SITE_AUTH` points to it.
The default (`/dev/null`, set in `docker-compose.yml`) keeps the site public, so the CI smoke test
and `install.sh`'s public checks are unaffected. Credentials: **test / test**.

On the host, to make the site private:

```bash
cd /opt/alex/alex_mcp
echo 'SITE_AUTH=/etc/caddy/auth.caddy' >> .env
docker compose up -d web
```

To make it public again: set `SITE_AUTH=/dev/null` in `.env` (or remove the line) and
`docker compose up -d web` again. Neither needs an image rebuild.

- `/healthz` (container healthcheck) and `/config.json` (install.sh check; only advertises the public
  API URL) stay open; everything else — pages, assets, sitemap — requires the password.
- Only the site is gated: `/mcp*` and `api.mcp.alex-app.fr` are routed to the API by the edge, outside the
  site gate (`POST /mcp` has its own authorization, below; the REST data stays reachable through the API).
- The e2e workflow (`e2e.yaml`) fetches the site without credentials: its web checks fail while the
  gate is on — expected; run it again after reopening.
- Change the password: `docker run --rm caddy:2.11.9-alpine caddy hash-password --plaintext '<pw>'
  --algorithm bcrypt --bcrypt-cost 10`, put the hash in `frontend/auth.caddy`, rebuild the image.

## Database

Postgres database `legi`, user `legi` (the e-actes.app API shares the instance with its own `eactes` schema
and user: never touched from here). Schemas: `alex_mcp_legi` (Légifrance from the DILA archives),
`alex_mcp_judilibre` (the JUDILIBRE copy), `alex_mcp` (Flyway history and technical tables); `public` is
kept empty. The application sets its own search_path, so `ALEX_MCP_DB_URL` names the database only
([docs/DATAMODEL.md](docs/DATAMODEL.md)). `docker compose exec db psql -U legi -d legi`.

One-shot scripts (not Flyway migrations: run once, by hand, application stopped) live in `deploy/oneshot/`;
`2026-12-reorg-schemas.sql` moved the former `public` and `judilibre` schemas there (v0.8.0), with its rollback.

## Data import (DILA LEGI)

**JUDILIBRE copy** ([docs/JUDILIBRE-importer.md](docs/JUDILIBRE-importer.md), plan:
[docs/JUDILIBRE-importer-plan.md](docs/JUDILIBRE-importer-plan.md)). The API stays a proxy (`live`); the importer
keeps a full copy in the `alex_mcp_judilibre` schema, with its replay archives in `$ALEX_MCP_DATA_DIR/judilibre`:

- first full import (once, outside 23:45–00:15): `docker compose run --rm importer judilibre-full`
  (~1 h 15 of download); `alex-mcp-judilibre-resume.timer` resumes it hourly if it stopped (exit 75 = paused,
  incomplete or yielded: resumed later);
- then `sync` applies the JUDILIBRE delta nightly, and the /stats check on Sundays;
- status (needs an e-actes token): `GET /judilibre-copie/status`; same alerts as the `judilibreCopie` health
  indicator (`WARNING`, served 200). In SQL: `SELECT jurisdiction, status, received, expected FROM alex_mcp_judilibre.slice`;
- replay without the API: `docker compose run --rm importer reimport judilibre` (rebuilds the ES index too
  when it is enabled);
- ES index `legi_judilibre` (phase B2, off by default): `ALEX_MCP_JUDILIBRE_INDEX=true` in `/opt/alex/alex_mcp/.env`; the
  next importer command (`sync`, `search-sync`, `reindex`) builds it from Postgres (resumable, ≈ 30–35 GB
  estimated), then each `sync` applies the JUDILIBRE changes after the delta; a mapping change (new release)
  makes the next `sync` rebuild it;
- service mode `ALEX_MCP_JUDILIBRE_BACKEND` in `/opt/alex/alex_mcp/.env`, then `docker compose up -d api` (read at startup):
  `live` (default, the API as is), `shadow` (the API, compared in the background with the copy — ids only, no
  extra PISTE call; results in the `shadow` block of the status route, verdict `valide`), `local` (the copy,
  live fallback when it is older than `ALEX_MCP_JUDILIBRE_MAX_STALENESS`, 48h, or fails). `shadow` and `local`
  need `ALEX_MCP_JUDILIBRE_INDEX=true`. The answer header `X-Judilibre-Backend` says who answered (live or local).

Pipeline and data model: [docs/DATAMODEL.md](docs/DATAMODEL.md). On the host:

- `alex-mcp-sync.timer` (installed by `install.sh`) runs `alex-mcp-sync.service` every night at 23:45 Paris time:
  `docker compose run --rm importer sync` — every dataset (LEGI codes/laws, CAPP + CASS jurisprudence).
  The first run downloads each full dump (LEGI ~1.3 GB, CAPP ~0.3 GB, CASS ~0.26 GB); a dataset that fails does not stop the others
  but fails the unit (journalctl shows it).
- Run it now: `systemctl start alex-mcp-sync.service`; follow: `journalctl -u alex-mcp-sync.service -f`.
- History: `docker compose exec db psql -U legi legi -c 'select dataset, archive, kind, status from import_run order by id'`.
- Replay one archive: `docker compose run --rm importer import LEGI_20261216-221227.tar.gz`
  (a `DONE` archive is skipped). Rebuild the search indices: `docker compose run --rm importer reindex`.
  It can run **at any time**, even during the nightly `sync`: importer commands take turns (Postgres advisory
  lock, waiting up to 2 h), the API keeps reading the previous index behind the alias until the atomic swap,
  and a rebuild that stops half-way (crash, `docker stop`, deploy) carries on in the same index at the next
  `reindex`, `sync` or `search-sync` (progress in `search_rebuild`). Indices left behind by a crash are deleted
  at the next run. Only cost: the old and new index coexist on disk, and the load slows searches a little.
- Re-import from scratch (after an importer fix that changes the stored data):
  `docker compose run --rm importer reimport [legi|capp|cass]…` (default: every dataset) — resets the dataset's
  `import_run` chronology, re-applies the latest full dump in `data/dila/` plus every newer delta, and
  rebuilds its search indices. The API
  keeps serving the old data until the full dump's transaction commits (~6 min for 2.8M documents,
  ~25 min total), so no downtime; the nightly `sync` is unaffected (it resumes from the new runs).
- Archives: `/opt/alex/alex_mcp/data/dila/` (kept; owned by uid 10001, the image's user).

### Automatic deploy (systemd timer)

`deploy/autodeploy.sh` is installed as `/usr/local/sbin/alex-mcp-autodeploy` by step 7 of `deploy/install.sh`, with
`alex-mcp-autodeploy.timer` waking it every 3 minutes. A run pulls `api` and `web`, recreates only the services whose
container does not run the image its tag now points to, waits for them to be healthy, checks
`http://127.0.0.1:8080/healthz/readiness`, writes `/var/lib/alex-mcp-autodeploy/state.json` and drops the replaced
images. The database, Elasticsearch and the one-shot `importer` are never touched.

**Images and compose files move here.** Each run also fetches `docker-compose.yml` and
`docker-compose.prod.yml` at the commit the `api` image was built from (its `org.opencontainers.image.revision`
label), validates them against this host's `.env`, installs them (the previous ones kept as `*.prev`) and then
recreates `api` and `web`; `COMPOSE_SYNC=0` in `autodeploy.env` turns that off. `.env`, the Caddy sites, the
systemd units and `alex-mcp-sync` still go through `deploy/install.sh`. This stack publishes `:main` on every merge to `main` (build.yaml has no release channel),
so the timer deploys each merged pull request; `ALEX_MCP_IMAGE_TAG=X.Y.Z` in `.env` pins the host instead.

```bash
systemctl start alex-mcp-autodeploy.service                         # deploy now, without waiting for the tick
journalctl -u alex-mcp-autodeploy.service -f                        # follow a run
DRY_RUN=1 /usr/local/sbin/alex-mcp-autodeploy                       # pull and report, change nothing
echo 'ENABLED=0' >> /opt/alex/alex_mcp/autodeploy.env                    # kill switch, no unit change
systemctl disable --now alex-mcp-autodeploy.timer                   # stop checking entirely
```

## Operations

```bash
cd /opt/alex/alex_mcp
docker compose ps
docker compose logs -f api
docker compose exec db psql -U legi legi
docker compose exec es sh -c 'curl -su elastic:$ELASTIC_PASSWORD localhost:9200/_cat/indices?v'
```

API contracts: `https://api.mcp.alex-app.fr/swagger-ui.html` — the spec selector offers the Légifrance
swagger (served from `/legifrance-v2.json`, operations under `/legifrance`; implemented operations answer
like the live PISTE API, the others 501 until implemented) and the JUDILIBRE contract of the Cour de
cassation (served from `/judilibre.json`; operations under `/judilibre`, proxied to the live JUDILIBRE API
on PISTE — the app credentials live in `/opt/alex/alex_mcp/.env`, `ALEX_MCP_JUDILIBRE_CLIENT_ID/SECRET`; without them
the proxy answers 502).

Health: `https://api.mcp.alex-app.fr/healthz/readiness` (api + Postgres + Elasticsearch),
`/healthz/liveness` (process only, used by the container healthcheck).

MCP server: `https://mcp.alex-app.fr/mcp` (also
`https://api.mcp.alex-app.fr/mcp`) — it lives in the api container (`fr.alex_app.mcp.mcp`), the edge only
routes `/mcp*` to `mcp-api` (tools, clients and coverage in [docs/MCP.md](docs/MCP.md)). `POST /mcp` is
authorized by **e-actes.app account tokens**: DPoP-bound ES256 access tokens issued by
`https://api.alex-app.fr` (`ALEX_MCP_AUTH_ISSUER`, JWKS at `<issuer>/.well-known/jwks.json`), resource
`https://mcp.alex-app.fr`, scope `mcp:tools`, roles `CUSTOMER`/`FREEBIE` — verified offline by
`fr.alex_app.mcp.auth` (e-actes.app/DESIGN.md §2); anonymous calls get `401` + a `DPoP` challenge, only the
`GET /mcp` card is public. Its JUDILIBRE answers are cached in-process 1 day (saves the PISTE quota).
`docker compose logs -f api | grep mcp:` shows one line per tool call (IP, account/device, tool, duration —
never the query, never the token).

## Removing it

```bash
rm /opt/pianoml/edge/caddy/sites/mcp.caddy
docker exec pianoml-edge-caddy-1 caddy validate --config /etc/caddy/Caddyfile \
  && docker exec pianoml-edge-caddy-1 caddy reload --config /etc/caddy/Caddyfile
cd /opt/alex/alex_mcp && docker compose down      # data stays in /opt/alex/alex_mcp/data
```
