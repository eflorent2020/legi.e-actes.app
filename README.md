# mcp.alex-app.fr

The product is **mcp.alex-app.fr**: the public site and the MCP server live at
https://mcp.alex-app.fr. **The API host** — https://api.mcp.alex-app.fr serves every API path
(`/swagger-ui.html`, `/legifrance-v2.json`, `/judilibre.json`, `/healthz/readiness`, `/mcp`). Variables are `ALEX_MCP_*`, configuration keys `alex.alex_mcp.*`; the repository keeps its name.

Goal: serve the same API as Légifrance
(PISTE swagger 2.4.2, vendored in [`backend/src/main/resources/openapi/`](backend/src/main/resources/openapi/README.md))
from the DILA LEGI open data (`https://echanges.dila.gouv.fr/OPENDATA/LEGI/`: a full `Freemium_legi_global_*.tar.gz`
plus incremental `LEGI_*.tar.gz` deltas, the latter handy for tests).

| Directory | What |
|---|---|
| [`backend/`](backend/) | API + MCP server (Alex DPoP authorization), Spring Boot 4.2 / Java 25 → https://api.mcp.alex-app.fr, https://mcp.alex-app.fr/mcp |
| [`frontend/`](frontend/) | web client, Angular 22 (static build served by Caddy) → https://mcp.alex-app.fr |
| [`deploy/`](deploy/) | edge Caddy site file, systemd nightly sync, host install script |
| [`docs/`](docs/) | [data model and import pipeline](docs/DATAMODEL.md), [MCP server](docs/MCP.md), [platform stats API](docs/STATS.md) |
| [`scripts/`](scripts/) | CI image smoke test |
| [`.github/`](.github/) | CI/CD workflows, Dependabot |

```
Internet ─443─► edge Caddy (shared, /opt/pianoml/edge; TLS + Let's Encrypt)
                  │ sites/mcp.caddy
                  ├─ mcp.alex-app.fr       → mcp-web:8080  (Caddy, Angular static + /config.json)
                  │    └─ /mcp*            → mcp-api:8080  (the MCP server lives in the API)
                  └─ api.mcp.alex-app.fr  → mcp-api:8080  (Spring Boot, /mcp too)
                                              ├─ db  postgres:19   (private network)
                                              └─ es  elasticsearch:9.5 (private network)
```

The API serves the Légifrance contract under the `/legifrance` prefix (`POST /legifrance/consult/getArticle`,
…; Swagger UI at `/swagger-ui.html`): the implemented consult operations (`getArticle`, `getArticleWithIdAndNum`,
`getArticleByCid`, `getSectionByCid`, `relatedLinksArticle`, `concordanceLinksArticle`,
`sameNumArticle`, `legiPart`, `lawDecree`, `code`, `code/tableMatieres`, `legi/tableMatieres`,
`getCodeWithAncienId`) answer like the live PISTE API — checked field by field against recorded
references (`tools/piste`); the others answer `501 Not Implemented` until implemented.
It also mirrors the JUDILIBRE contract (Cour de cassation, vendored in the same
[`openapi/`](backend/src/main/resources/openapi/README.md) directory) under `/judilibre`
(`GET /judilibre/search`, …): a generic proxy forwards every request to the live JUDILIBRE API on PISTE
(cached OAuth Bearer; no authentication on our side, `502` without the `ALEX_MCP_JUDILIBRE_CLIENT_ID/SECRET`
credentials) and returns its answer as is. The Swagger UI spec selector offers the two contracts
("legifrance", "judilibre").
The data comes from the DILA LEGI archives through the importer (same image,
`docker compose run --rm importer sync`, nightly on the server): see [docs/DATAMODEL.md](docs/DATAMODEL.md).

A public platform endpoint `GET /stats` ([docs/STATS.md](docs/STATS.md)) serves the measured volumes —
Légifrance articles, texts and codes, CASS/CAPP decisions, Judilibre decisions — with a per-source update
date, cached 24 h (ETag/304). It reads Postgres only (no PISTE call); the frontend consumes it with a static
fallback. `/judilibre/stats` stays the JUDILIBRE contract, untouched.

An MCP server lives in the API itself (`fr.alex_app.mcp.mcp`, JSON-RPC 2.0 over `POST /mcp`), advertised at
https://mcp.alex-app.fr/mcp: 7 French-law tools for AI assistants — `legifrance_consulter` /
`legifrance_rechercher` and the Judilibre suite — answering formatted French text from the same services as
the REST API. Calls are authorized by **alex-app.fr account tokens**: DPoP-bound ES256 access tokens
(`Authorization: DPoP <token>` + a `DPoP` proof per request, resource `https://mcp.alex-app.fr`, scope
`mcp:tools`, roles `CUSTOMER`/`FREEBIE`), verified offline against the issuer's JWKS — the contract is
`alex-app.fr DESIGN.md` §2, the implementation `fr.alex_app.mcp.auth`, the details [docs/MCP.md](docs/MCP.md).
Only the `GET /mcp` card is public.

State is on the host disk (bind mounts): `$ALEX_MCP_DATA_DIR/postgres`, `$ALEX_MCP_DATA_DIR/elasticsearch`.

## Local

```bash
cp .env.example .env            # set the two passwords
mkdir -p data/postgres data/elasticsearch
docker compose up -d --build
curl localhost:8090/healthz/readiness     # api: {"status":"UP"} once db + es are up
open http://localhost:8081                # web
curl -s localhost:8090/mcp | head         # mcp: the 405 card (POST /mcp needs an Alex DPoP token)
```

Without Docker: `cd backend && ./mvnw spring-boot:run` (needs db + es: `docker compose up -d db es`),
`cd frontend && npm start` (http://localhost:4200; set `ALEX_MCP_API_URL` for the container only).

## Branches, CI/CD

Same flow as the OCR API (`eflorent2020/openpaddle`): trunk-based on `main`.

- Work on a branch, open a pull request to `main`: **CI** (`.github/workflows/ci.yaml`) runs backend tests,
  frontend tests + production build, actionlint, and builds both images and smoke tests them against real
  Postgres + Elasticsearch (`scripts/ci_smoke.sh`).
- Merge to `main`: **Build** (`build.yaml`) re-runs CI, builds, smoke tests, then pushes
  `ghcr.io/eflorent2020/legi-{api,web}:main` and `:sha-<12>`.
- Release: tag `vX.Y.Z` on `main` → `:X.Y.Z`, `:X.Y`, `:latest`.
- Deploy is manual (`deploy/install.sh`, [DEPLOY.md](DEPLOY.md)), followed by **E2E** (`e2e.yaml`, also daily)
  against production. `cleanup-ghcr.yaml` keeps the last 20 versions of each image; Dependabot updates
  Maven, npm, Docker base images and actions weekly.

## Deploy

```bash
ssh root@poney.pianoml.org 'bash -s' < deploy/install.sh
```

See [DEPLOY.md](DEPLOY.md).

## License

[AGPL-3.0-only](LICENSE) — GNU Affero General Public License v3, without the "or later" clause.
The MCP server and its website are under the same license: anyone running a modified version as a
network service must offer its source to the users interacting with it (section 13). Third-party
dependencies keep their own licenses.
