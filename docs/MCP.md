# The public MCP server (…/mcp)

A public [Model Context Protocol](https://modelcontextprotocol.io) server giving AI assistants access to
the official French legal databases. It lives **inside the API** (`app.eactes.legi.mcp.McpServer`, same
Spring Boot process as `/legifrance` and `/judilibre`): the tools call the same services as the REST API —
codes and statutes from the DILA open data (Postgres + Elasticsearch), Judilibre through the backend's
proxy to the live JUDILIBRE API on PISTE. No authentication yet.

| | |
|---|---|
| Endpoints | `https://mcp.e-actes.app/mcp` (edge route `/mcp*` → the API) and `https://api.legi.e-actes.app/mcp` |
| Transport | MCP “Streamable HTTP”: JSON-RPC 2.0 over `POST`, plain JSON answers (no session, no SSE stream) |
| Methods | `initialize`, `ping`, `tools/list`, `tools/call` (JSON-RPC batches accepted, notifications → `202`) |
| Protocol versions | `2025-06-18`, `2025-03-26`, `2024-11-05` |
| Authentication | **none yet** — the server is public (rate limiting to come if needed) |
| Answers | French text formatted for an assistant (references, identifiers, long texts chunked with a `debut` cursor) |
| Code | [`backend/src/main/java/app/eactes/legi/mcp/`](../backend/src/main/java/app/eactes/legi/mcp/) — port of the MCP server of the Obsidian plugin `e-actes` (`src/mcp/`) |

`GET /mcp` answers `405` with a JSON card (name, tools, how to connect) instead of a stack of HTML.

The server name advertised in `initialize` (`serverInfo`) is **`mcp-e-actes`**. The former public address
`https://legi.e-actes.app/mcp` still answers — the old host only 301-redirects to `mcp.e-actes.app`, and
`/mcp*` keeps being routed to the API in place — but it is no longer the address to publish.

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

A `501` never means “not found”: the operation is part of the served contract but is not implemented yet;
the error text tells the assistant which tool to use instead, and it never retries. Without
`LEGI_JUDILIBRE_CLIENT_ID/SECRET`, the Judilibre tools answer the same kind of readable error.

## Client configuration

Claude Code:

```bash
claude mcp add --transport http mcp-e-actes https://mcp.e-actes.app/mcp
```

`.mcp.json` / Cursor / Cline / any “streamable HTTP” client:

```json
{
  "mcpServers": {
    "mcp-e-actes": {
      "type": "http",
      "url": "https://mcp.e-actes.app/mcp"
    }
  }
}
```

No header, no token.

## Design notes

- **No second service**: the MCP server is a `@RestController` of `legi-api`; adding a tool is adding a
  `Tool` to `LegifranceTools` / `JudilibreTools`, whose parameters are declared once (`Params`: JSON
  schema for the assistant *and* validation of what comes back), and whose answers are formatted in
  French by pure functions (tests).
- **Quota**: `JudilibreUpstream` caches the upstream answers 7 days (LRU, 5000 entries, in-process) —
  each cache hit saves a PISTE call shared with the web clients. The plugin's SQLite file cache became
  this in-process cache; a persistent one would only survive restarts.
- **Privacy**: answers are official-public data; the tools ask assistants to send no party names (the
  JUDILIBRE search leaves towards the live API). Logs record client IP, tool, duration, error — never
  the query.
- Ported from the plugin e-actes (`src/mcp/`): protocol, parameter checks, text formatting and the seven
  tools; the PISTE OAuth client became our own services + `JudilibreUpstream`.

## Tests

`backend`: `McpFormatTest` (pure functions + recorded real Judilibre answers,
`src/test/resources/judilibre/`), `McpServerTest` (the JSON-RPC transport and the tools against the web
slice), `JudilibreUpstreamTest` (token, cache, errors against the fake PISTE), `SearchServiceTest`
(the /search request → Elasticsearch DSL and the PISTE-shaped assembly, pure). `scripts/ci_smoke.sh`
exercises the built image end to end (an article imported from the fixtures answers through
`legifrance_consulter` and `legifrance_rechercher`), and the e2e workflow checks the live `/mcp` on both hosts
(`mcp.e-actes.app`, `api.legi.e-actes.app`) daily. Field-level parity of `/search` with the live PISTE API:
`tools/piste/compare.py` against the recorded `search-*.json` references (ranking, totals and facet counts
are index-specific — documented gaps; the deterministic anchors are the article-number searches).
