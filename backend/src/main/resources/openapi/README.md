# Vendored contracts

The two contracts of this project: copies of what the upstreams publish, carrying only this deployment's
mount prefixes on their paths (`/legifrance`, `/judilibre`) — when an upstream evolves, the file is replaced
and the prefixes reapplied. Everything else specific to this deployment (host, security, tags) is applied
outside the files: `pom.xml` generates the Java interfaces and models from the Légifrance one (the
JUDILIBRE endpoints are proxied, nothing is generated from them), `SpecController` serves the rewritten
copies to Swagger UI and clients.

The rewritten host is the API host, `api.legi.e-actes.app`, which the rebranding did not move: the product's
site — and its public MCP server — is https://mcp.alex-app.fr, but every API path stays on the api host.

## `legifrance-v2.json` — the Légifrance API (swagger 2.0)

The Légifrance API swagger published on PISTE, **version 2.4.2** (68 operations), production variant
(`host: api.piste.gouv.fr`, base path `/dila/legifrance/lf-engine-app`, production OAuth), with every path
carrying the `/legifrance` prefix. Generated: one controller interface per tag + the models
(`fr.alex_app.mcp.generated.*`); served: host, base path and OAuth rewritten for this deployment.

Why this version (checked 2026-12-19):
- It is the latest one published: every copy in circulation since 2025 is 2.4.2, the most recent committed on
  2026-12-17. PISTE blocks its own `/v2/api-docs` (403) and the portal was down (503) on that day.
- The live API implements it: `consult/getArticle` returns fields that only 2.4.2 declares
  (`comporteLiensSP`, `infosComplementaires`…). `misc/commitId` reports engine build 3.2.3.

Where the live API differs from this swagger, we answer like the live API (e.g. dates as epoch milliseconds,
`isMultipleVersions` instead of `multipleVersions`): see the parity tool `tools/piste/` and its reference
responses in `backend/src/test/resources/piste/` (its `--prefix` defaults to `/legifrance`; the PISTE-side
record paths stay unprefixed).

To update: download the swagger from the Légifrance API page of piste.gouv.fr (production variant), re-apply
the `/legifrance` prefix on the 68 path keys, run `./mvnw verify` (the build fails if an implemented
operation changed signature), then re-record the references (`tools/piste/record.py`) and run the parity
check (`tools/piste/compare.py`).

## `judilibre.json` — the JUDILIBRE API (OpenAPI 3.0.2)

Mirror of `public/JUDILIBRE-public.json` of Cour-de-cassation/judilibre-search, **version 1.2.5**
(8 operations), pinned at commit `e2510005d1df824b18853da2af7c6632459415fb`, with every path carrying the
`/judilibre` prefix — the only difference with upstream (8 lines):
https://raw.githubusercontent.com/Cour-de-cassation/judilibre-search/e2510005d1df824b18853da2af7c6632459415fb/public/JUDILIBRE-public.json

Nothing is generated from it: the endpoints are a generic pass-through proxy (`JudilibreProxyController`) —
every request under `/judilibre` is forwarded, as is, to the live JUDILIBRE API on PISTE
(`alex.alex_mcp.judilibre.url`, default `https://api.piste.gouv.fr/cassation/judilibre/v1.0`) with our cached PISTE
OAuth Bearer (`fr.alex_app.mcp.piste.PisteAuth`; the app credentials `ALEX_MCP_JUDILIBRE_CLIENT_ID/SECRET` of
`.env`), and the upstream answer returns unchanged. Our side has no authentication; without credentials or
a reachable upstream the proxy answers 502. Served as `/judilibre.json`: operations grouped under a
`judilibre` tag, security (the `KeyId` API key) removed.

To update: download the upstream `JUDILIBRE-public.json`, re-apply the `/judilibre` prefix on the 8 path
keys, run `./mvnw verify` (the tests check the served document).
