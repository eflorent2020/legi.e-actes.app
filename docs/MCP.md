# The MCP server (…/mcp)

A [Model Context Protocol](https://modelcontextprotocol.io) server giving AI assistants access to
the official French legal databases and the BODACC. It lives **inside the API** (`fr.alex_app.mcp.mcp.McpServer`, same
Spring Boot process as `/legifrance` and `/judilibre`): the tools call the same services as the REST API —
codes and statutes from the DILA open data (Postgres + Elasticsearch), Judilibre through the backend's
proxy to the live JUDILIBRE API on PISTE. Calls are authorized by **alex-app.fr account tokens** (DPoP-bound
ES256 access tokens, verified offline — see below); only the `GET /mcp` card is public.

| | |
|---|---|
| Endpoints | `https://mcp.alex-app.fr/mcp` (edge route `/mcp*` → the API) and `https://api.mcp.alex-app.fr/mcp` |
| Transport | MCP “Streamable HTTP”: JSON-RPC 2.0 over `POST`, plain JSON answers (no session, no SSE stream) |
| Methods | `initialize`, `ping`, `tools/list`, `tools/call` (JSON-RPC batches accepted, notifications → `202`) |
| Protocol versions | `2025-06-18`, `2025-03-26`, `2024-11-05` |
| Authorization | `Authorization: DPoP <access token>` + `DPoP: <proof>` on every `POST` — alex-app.fr tokens, resource `https://mcp.alex-app.fr`, scope `mcp:tools`, roles `CUSTOMER` or `FREEBIE`; `Authorization: Bearer` only for client `alex-assistant` (MCP assistants: Claude Code / Claudian) |
| Answers | French text formatted for an assistant (references, identifiers, long texts chunked with a `debut` cursor) |
| Code | [`backend/src/main/java/fr/alex_app/mcp/mcp/`](../backend/src/main/java/fr/alex_app/mcp/mcp/) — port of the MCP server of the Obsidian plugin `Alex` (`src/mcp/`) |

`GET /mcp` answers `405` with a JSON card (name, tools, how to connect) instead of a stack of HTML.

The server name advertised in `initialize` (`serverInfo`) is **`mcp-alex-app`**.

## Tools

| Tool | What | Status |
|---|---|---|
| `legifrance_consulter` | Full text of a document by its identifier (`LEGIARTI…`, `LEGISCTA…`, `LEGITEXT…`), with a dated version (`date`) and chunked reading (`debut`) | ✅ codes and statutes, from the DILA open data (same services as `/legifrance/consult/*`) |
| `legifrance_rechercher` | Full-text search across the Légifrance fonds | ✅ codes, lois et décrets from the DILA open data (`POST /legifrance/search`, Elasticsearch): funds `ALL`, `CODE_ETAT`, `CODE_DATE`, `LODA_ETAT`, `LODA_DATE`; the other funds of the contract (JORF, JURI, CETAT, CONSTIT, KALI…) answer a readable `501` — no such dataset here |
| `judilibre_rechercher` | Search of judicial decisions (filters: chamber, type, publication, solution, dates, zones…) | ✅ live JUDILIBRE API through the backend (same OAuth as the `/judilibre` proxy) |
| `judilibre_decision` | Full (pseudonymized) text of a decision by its Judilibre id | ✅ |
| `judilibre_citant_article` | Decisions citing a given statute article (the “textes appliqués” zone), most recent first | ✅ |
| `jurisprudence_question` | On a legal question: the most relevant *and* the most recent published decisions (two calls, deduplicated) | ✅ |
| `judilibre_taxonomie` | Possible values of a search filter (`chamber`, `solution`, `location`…) | ✅ |
| `bodacc_rechercher` | Multi-criteria search over the 52 M BODACC notices: full text (or exact phrase), family, notice type, bulletin, SIREN, name, département, postcode, town, court, dates; cursor pagination (`curseur` = date:rank, past the API's 10 000 offset cap) | ✅ live BODACC open API (`/records`); the name searched **is** sent to the DILA |
| `bodacc_entreprise` | A company's whole BODACC history by SIREN: summary (name, form, address, registration, last accounts filing, proceedings with the latest judgment, striking-off) then chronology, accounts filings optional | ✅ same API (`/exports/json`) |
| `bodacc_annonce` | Full text of a BODACC notice by its id (`A202602384036`) or its bodacc.fr URL: persons, establishments, judgment, deed, previous notice | ✅ live BODACC open API of the DILA (OpenDataSoft, no credentials; `alex.alex_mcp.bodacc.url`), cached 10 min |
| `bodacc_procedures_collectives` | Collective, conciliation and rétablissement professionnel notices filtered by a normalized judgment nature (opening, conversion, plan, closing, sanction, claims filing, appeal, provisional administration…), recognised from the DILA label *and* the judgment text (judicial courts often publish « Autre jugement et ordonnance »); pages filled after local verification, cursor pagination | ✅ live BODACC open API (`jugement like "…"`, then checked here) |
| `bodacc_referentiel` | Possible values of the `bodacc_*` filters, and the official BODACC glossary of the DILA (`glossaire` dataset) | ✅ |
| `bodacc_retablissement_personnel` | Rétablissement personnel (with/without liquidation, opening, closing) and surendettement notices, recognised from the judgment text and classified; optional rétablissement professionnel; name and court filtered server side (never sent to the DILA) | ✅ same API (`/exports/json`, then classified here) — design: [BODACC-conception.md](BODACC-conception.md) |

A `501` never means “not found”: the operation is part of the served contract but is not implemented yet;
the error text tells the assistant which tool to use instead, and it never retries. Without
`ALEX_MCP_JUDILIBRE_CLIENT_ID/SECRET`, the Judilibre tools answer the same kind of readable error.

## Authorization (alex-app.fr accounts)

The contract is [`alex-app.fr DESIGN.md`](https://github.com/eflorent2020/e-actes.app/blob/main/DESIGN.md)
(§2, “A service: checking authorization”); the API `api.alex-app.fr` is the identity provider. On every
`POST /mcp`, in this order — any failure is a `401` with
`WWW-Authenticate: DPoP error="invalid_token", algs="ES256"` (no detail on which check failed):

1. `Authorization: DPoP <jwt>` — never `Bearer`: a DPoP-bound token must not be accepted as bearer.
2. JWT header: `alg` exactly `ES256`, `typ` exactly `at+jwt`, a `kid` — checked before any key lookup
   (`none`, `HS256`, embedded `jwk`/`jku`/`x5u` are ignored, never followed).
3. Signature by the JWKS entry with that `kid` (`https://api.alex-app.fr/.well-known/jwks.json`, cached
   ≤ 10 min; an unknown `kid` refetches at most once per minute — keys rotate daily and on API restarts).
4. Claims: `iss` = the issuer, `aud` contains `https://mcp.alex-app.fr`, `exp`/`nbf` within 60 s of skew,
   `client_id` = `alex-desktop`.
5. The `DPoP` proof (exactly one header): `dpop+jwt` ES256 signed by a public P-256 key, `htm`/`htu` of this
   request as the client sees it behind Caddy, `iat` within ±60 s, `ath` = base64url(sha256(token)), a `jti`
   never seen in the last 5 min, and the key's RFC 7638 thumbprint = the token's `cnf.jkt`.
6. Authorization: `scope` contains `mcp:tools` and `roles` contain `CUSTOMER` or `FREEBIE` — otherwise
   `403` `error="insufficient_scope"`.

Implementation: [`backend/src/main/java/fr/alex_app/mcp/auth/`](../backend/src/main/java/fr/alex_app/mcp/auth/)
(`McpAuthFilter` on `POST /mcp`, Nimbus JOSE for the cryptography). Configuration `alex.alex_mcp.auth.*`
(`ALEX_MCP_AUTH_ISSUER`, `ALEX_MCP_AUTH_JWKS_URL`, `ALEX_MCP_AUTH_RESOURCE`, `ALEX_MCP_AUTH_SCOPE`, `ALEX_MCP_AUTH_CLIENT_ID`,
`ALEX_MCP_AUTH_ROLES`, `ALEX_MCP_AUTH_PROTECT`); the defaults are the production values. Tokens live 5 min: the
client refreshes them with its refresh token, the server needs no revocation check. Logs and quotas use
`sub` (the account) and `sid` (the device) — never the token or the proof.

## Client configuration

A client must speak the desktop flow of `DESIGN.md` §1: authorize the account once in the system browser
(`https://www.alex-app.fr/autoriser`, PKCE + DPoP key), then send on **every** request
`Authorization: DPoP <access token>` and a fresh `DPoP` proof (`htm=POST`,
`htu=https://mcp.alex-app.fr/mcp`, `ath`, unique `jti`). The reference client is the Alex desktop app
(Java reference: `DesktopApp.java` in the API's tests).

A static-header configuration (`.mcp.json` with a fixed `Authorization` header) **cannot** work: a DPoP proof is
signed per request and never reused.

**MCP assistants** (Claude Code, hence Claudian in Obsidian, whatever model it runs; any MCP client with a preset
client id, PKCE and a loopback callback) use the OAuth client `alex-assistant`: the assistant signs in itself
(`/mcp`, browser, consent on `https://www.alex-app.fr/autoriser`) and gets **bearer** tokens for this server only
(no `cnf`, no proof; `alex.alex_mcp.auth.bearer-client-ids`, `ALEX_MCP_AUTH_BEARER_CLIENT_IDS`, default `alex-assistant`, empty =
DPoP only). A token bound to a key is never accepted as bearer, and the desktop app keeps DPoP. The Obsidian plugin
writes this entry in the vault's `.mcp.json`:

```json
{
  "mcpServers": {
    "Alex": {
      "type": "http",
      "url": "https://mcp.alex-app.fr/mcp",
      "oauth": {
        "clientId": "alex-assistant",
        "scopes": "mcp:tools",
        "authServerMetadataUrl": "https://api.alex-app.fr/.well-known/oauth-authorization-server"
      }
    }
  }
}
```

Without credentials the server answers `401` and the challenge above; `GET /mcp` stays a public card.

## Design notes

- **No second service**: the MCP server is a `@RestController` of `mcp-api`; adding a tool is adding a
  `Tool` to `LegifranceTools` / `JudilibreTools`, whose parameters are declared once (`Params`: JSON
  schema for the assistant *and* validation of what comes back), and whose answers are formatted in
  French by pure functions (tests).
- **Source**: the tools read JUDILIBRE through the mode's router (`ALEX_MCP_JUDILIBRE_BACKEND`, live by default,
  see DEPLOY.md); each answer ends with a « Source : JUDILIBRE en direct » or « Source : copie locale du … »
  line.
- **Quota**: `JudilibreUpstream` caches the upstream answers 1 day (LRU, 5000 entries, in-process) —
  each cache hit saves a PISTE call shared with the web clients. The plugin's SQLite file cache became
  this in-process cache; a persistent one would only survive restarts.
- **Privacy**: answers are official-public data; the tools ask assistants to send no party names (the
  JUDILIBRE search leaves towards the live API). Logs record client IP, the calling account and device
  (`sub`/`sid`), tool, duration, error — never the query, never the token or the proof.
- Ported from the plugin Alex (`src/mcp/`): protocol, parameter checks, text formatting and the seven
  tools; the PISTE OAuth client became our own services + `JudilibreUpstream`.

## Tests

`backend`: `McpFormatTest` (pure functions + recorded real Judilibre answers,
`src/test/resources/judilibre/`), `McpServerTest` (the JSON-RPC transport and the tools against the web
slice), `JudilibreUpstreamTest` (token, cache, errors against the fake PISTE), `SearchServiceTest`
(the /search request → Elasticsearch DSL and the PISTE-shaped assembly, pure), and the authorization:
`DpopAuthorizerTest`, `DpopProofsTest`, `JwkKeysTest`, `McpAuthFilterTest`, `McpAuthWebTest` — real ES256
tokens and proofs against a fake issuer JWKS, every refusal of DESIGN.md §2. `scripts/ci_smoke.sh`
exercises the built image end to end with a fake issuer (`scripts/mcp_token.py`): an article imported from
the fixtures answers through `legifrance_consulter` and `legifrance_rechercher` with a DPoP token, and an
unauthenticated call is challenged. The e2e workflow checks the live `/mcp` gate on both hosts
(`mcp.alex-app.fr`, `api.mcp.alex-app.fr`) daily. Field-level parity of `/search` with the live PISTE API:
`tools/piste/compare.py` against the recorded `search-*.json` references (ranking, totals and facet counts
are index-specific — documented gaps; the deterministic anchors are the article-number searches).
