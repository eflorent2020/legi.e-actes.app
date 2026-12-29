#!/usr/bin/env bash
# Smoke test of the two built images together (CI, before any push; also runnable locally):
#   scripts/ci_smoke.sh alex-mcp-api:ci alex-mcp-web:ci
# Real Postgres + Elasticsearch (the images of docker-compose.yml) on a throwaway network:
#   1. api: container healthcheck healthy, /healthz/readiness UP (db + es), / answers, Flyway ran,
#      getArticle/getSectionByCid answer like PISTE on an empty database, an unimplemented
#      operation answers 501, the two contracts are served and the JUDILIBRE proxy, running without
#      the PISTE credentials, answers its degraded 502; /mcp challenges an unauthenticated call and
#      answers DPoP-authorized calls (fake issuer: scripts/mcp_token.py)
#   2. importer (same image): the LEGI, CAPP and CASS fixtures packed as a full dump then a delta each
#      -> Postgres -> Elasticsearch
#   3. web: pre-rendered pages served, /config.json reflects API_URL, real 404 on an unknown path
set -euo pipefail

API_IMAGE=${1:?usage: ci_smoke.sh <api-image> <web-image>}
WEB_IMAGE=${2:?usage: ci_smoke.sh <api-image> <web-image>}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
PG_IMAGE=$(awk '/image: postgres:/ {print $2; exit}' "$ROOT/docker-compose.yml")
ES_IMAGE=$(awk '/image: docker.elastic.co/ {print $2; exit}' "$ROOT/docker-compose.yml")
API_PORT=${SMOKE_API_PORT:-18090}
WEB_PORT=${SMOKE_WEB_PORT:-18091}
P=alex-mcp-smoke-$$
PASS=smoke-$(date +%s)
JWKS_PORT=${SMOKE_JWKS_PORT:-18095}
TOKEN_STATE=$(mktemp)
JWKS_PID=""

cleanup() {
    [ -n "$JWKS_PID" ] && kill "$JWKS_PID" 2>/dev/null || true
    rm -f "$TOKEN_STATE"
    for c in "$P-api" "$P-web" "$P-db" "$P-es"; do
        if docker inspect "$c" >/dev/null 2>&1; then
            [ "${SMOKE_FAILED:-0}" = 1 ] && { echo "--- logs of $c"; docker logs "$c" 2>&1 | tail -40 || true; }
            docker rm -f "$c" >/dev/null 2>&1 || true
        fi
    done
    docker network rm "$P" >/dev/null 2>&1 || true
}
trap cleanup EXIT
fail() { SMOKE_FAILED=1; echo "SMOKE FAILED: $*" >&2; exit 1; }

docker network create "$P" >/dev/null
# The fake Alex issuer: its JWKS must be reachable from the api container (the bridge gateway).
python3 -c 'import cryptography' 2>/dev/null || pip install --quiet cryptography \
    || pip install --quiet --break-system-packages cryptography
python3 "$ROOT/scripts/mcp_token.py" jwks --port "$JWKS_PORT" --state "$TOKEN_STATE" >/dev/null 2>&1 &
JWKS_PID=$!
for _ in $(seq 50); do
    curl -fsS "http://127.0.0.1:$JWKS_PORT/.well-known/jwks.json" >/dev/null 2>&1 && break
    sleep 0.2
done
grep -q '"keys"' <<< "$(curl -fsS "http://127.0.0.1:$JWKS_PORT/.well-known/jwks.json")" || fail "fake issuer JWKS"
GATEWAY=$(docker network inspect -f '{{(index .IPAM.Config 0).Gateway}}' "$P")
docker run -d --name "$P-db" --network "$P" --network-alias db \
    -e POSTGRES_DB=legi -e POSTGRES_USER=legi -e POSTGRES_PASSWORD="$PASS" "$PG_IMAGE" >/dev/null
docker run -d --name "$P-es" --network "$P" --network-alias es \
    -e discovery.type=single-node -e xpack.security.enabled=true -e xpack.security.http.ssl.enabled=false \
    -e xpack.ml.enabled=false -e ELASTIC_PASSWORD="$PASS" -e ES_JAVA_OPTS="-Xms512m -Xmx512m" "$ES_IMAGE" >/dev/null

echo "== waiting for Elasticsearch"
for _ in $(seq 90); do
    docker exec "$P-es" curl -fsS -u "elastic:$PASS" \
        'http://127.0.0.1:9200/_cluster/health?wait_for_status=yellow&timeout=2s' >/dev/null 2>&1 && break
    sleep 2
done

echo "== 1. api ($API_IMAGE)"
docker run -d --name "$P-api" --network "$P" -p "127.0.0.1:$API_PORT:8080" \
    -e ALEX_MCP_DB_URL=jdbc:postgresql://db:5432/legi -e ALEX_MCP_DB_USER=legi -e ALEX_MCP_DB_PASSWORD="$PASS" \
    -e ALEX_MCP_ES_URL=http://es:9200 -e ALEX_MCP_ES_USER=elastic -e ALEX_MCP_ES_PASSWORD="$PASS" \
    -e ALEX_MCP_CORS_ORIGINS="http://127.0.0.1:$WEB_PORT" \
    -e ALEX_MCP_AUTH_ISSUER="http://127.0.0.1:$API_PORT" \
    -e ALEX_MCP_AUTH_JWKS_URL="http://$GATEWAY:$JWKS_PORT/.well-known/jwks.json" "$API_IMAGE" >/dev/null
ready=""
for _ in $(seq 90); do
    ready=$(curl -fsS "http://127.0.0.1:$API_PORT/healthz/readiness" 2>/dev/null || true)
    [ "$ready" = '{"status":"UP"}' ] && break
    sleep 2
done
[ "$ready" = '{"status":"UP"}' ] || fail "readiness: '$ready'"
grep -q '"service":"mcp-api"' <<< "$(curl -fsS "http://127.0.0.1:$API_PORT/")" || fail "root banner"
docker exec "$P-db" psql -U legi -d legi -tAc 'select 1 from alex_mcp.flyway_schema_history limit 1' >/dev/null \
    || fail "flyway did not run"
for _ in $(seq 30); do
    [ "$(docker inspect -f '{{.State.Health.Status}}' "$P-api")" = healthy ] && break
    sleep 2
done
[ "$(docker inspect -f '{{.State.Health.Status}}' "$P-api")" = healthy ] || fail "api container healthcheck"
body=$(curl -fsS -X POST -H 'Content-Type: application/json' -d '{}' \
    "http://127.0.0.1:$API_PORT/legifrance/consult/getArticle")
grep -q '"article":null' <<< "$body" || fail "POST /consult/getArticle: $body (expected article null)"
body=$(curl -fsS -X POST -H 'Content-Type: application/json' -d '{}' \
    "http://127.0.0.1:$API_PORT/legifrance/consult/getSectionByCid")
grep -q '"listSection":\[\]' <<< "$body" || fail "POST /consult/getSectionByCid: $body (expected empty list)"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{}' \
    "http://127.0.0.1:$API_PORT/legifrance/consult/jorf")
[ "$code" = 501 ] || fail "POST /consult/jorf: $code (expected 501)"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{}' \
    "http://127.0.0.1:$API_PORT/consult/getArticle")
[ "$code" = 404 ] || fail "POST /consult/getArticle without the /legifrance prefix: $code (expected 404)"
grep -q '"swagger"' <<< "$(curl -fsS "http://127.0.0.1:$API_PORT/legifrance-v2.json")" || fail "contract not served"
grep -q '"openapi"' <<< "$(curl -fsS "http://127.0.0.1:$API_PORT/judilibre.json")" || fail "judilibre contract not served"
# the smoke container runs without the PISTE credentials: the proxy answers its degraded 502
code=$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$API_PORT/judilibre/healthcheck")
[ "$code" = 502 ] || fail "GET /judilibre/healthcheck without credentials: $code (expected 502)"
code=$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$API_PORT/healthcheck")
[ "$code" = 404 ] || fail "GET /healthcheck without the /judilibre prefix: $code (expected 404)"
config=$(curl -fsS "http://127.0.0.1:$API_PORT/v3/api-docs/swagger-config")
grep -q '"url":"/legifrance-v2.json"' <<< "$config" || fail "Swagger UI not configured on the Légifrance contract"
grep -q '"url":"/judilibre.json"' <<< "$config" || fail "Swagger UI not configured on the JUDILIBRE contract"
curl -fsSL -o /dev/null "http://127.0.0.1:$API_PORT/swagger-ui.html" || fail "Swagger UI not served"

# the MCP server, in the same process: JSON-RPC over POST /mcp, guarded by Alex DPoP tokens
# (alex-app.fr DESIGN.md §2). Without credentials: 401 + the DPoP challenge; Bearer is never accepted.
code=$(curl -s -o /tmp/mcp-401.json -D /tmp/mcp-401.h -w '%{http_code}' -X POST \
    -H 'Content-Type: application/json' "http://127.0.0.1:$API_PORT/mcp" \
    -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}')
[ "$code" = 401 ] || fail "POST /mcp without a token: $code (expected 401)"
grep -qi '^www-authenticate: DPoP error="invalid_token", algs="ES256"' /tmp/mcp-401.h \
    || fail "POST /mcp: no DPoP challenge ($(cat /tmp/mcp-401.h))"
grep -q '"error":"invalid_token"' /tmp/mcp-401.json || fail "POST /mcp: $(cat /tmp/mcp-401.json)"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
    -H 'Authorization: Bearer whatever' "http://127.0.0.1:$API_PORT/mcp" -d '{}')
[ "$code" = 401 ] || fail "POST /mcp with Bearer: $code (expected 401, DPoP-bound tokens are not bearer)"
# an authorized call: a fresh token + proof of the fake issuer for every request
mcp() {
    local pair
    pair=$(python3 "$ROOT/scripts/mcp_token.py" call --state "$TOKEN_STATE" \
        --issuer "http://127.0.0.1:$API_PORT" --htu "http://127.0.0.1:$API_PORT/mcp")
    curl -fsS -X POST -H 'Content-Type: application/json' \
        -H "Authorization: DPoP $(echo "$pair" | sed -n 1p)" -H "DPoP: $(echo "$pair" | sed -n 2p)" \
        "http://127.0.0.1:$API_PORT/mcp" -d "$1"
}
grep -q '"protocolVersion":"2025-06-18"' \
    <<< "$(mcp '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}')" \
    || fail "mcp initialize"
mcp '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' > /tmp/mcp-tools.json
for tool in legifrance_rechercher legifrance_consulter judilibre_rechercher judilibre_citant_article \
        jurisprudence_question judilibre_decision judilibre_taxonomie; do
    grep -q "\"$tool\"" /tmp/mcp-tools.json || fail "mcp tools/list: $tool missing"
done
code=$(curl -s -o /tmp/mcp-get.json -w '%{http_code}' "http://127.0.0.1:$API_PORT/mcp")
[ "$code" = 405 ] || fail "GET /mcp: $code (expected the 405 card)"
grep -q '"protocol"' /tmp/mcp-get.json || fail "GET /mcp: no card ($(cat /tmp/mcp-get.json))"
grep -q 'DPoP' /tmp/mcp-get.json || fail "GET /mcp: the card does not describe the DPoP authorization"
echo "mcp: /mcp challenges anonymous calls, answers DPoP-authorized POST (initialize, 7 tools) and the GET 405 card"
echo "api: ready (db + es), healthcheck healthy, getArticle like PISTE, judilibre proxy degraded 502, contracts served"

echo "== 2. importer"
ARCHIVES=$(mktemp -d)
chmod 755 "$ARCHIVES"
FIX="$ROOT/backend/src/test/resources/legi-archive"
CAPP_FIX="$ROOT/backend/src/test/resources/capp-archive"
CASS_FIX="$ROOT/backend/src/test/resources/cass-archive"
tar czf "$ARCHIVES/Freemium_legi_global_20200101-000000.tar.gz" -C "$FIX/full" legi
tar czf "$ARCHIVES/LEGI_20200102-000000.tar.gz" -C "$FIX/delta" 20200102-000000
tar czf "$ARCHIVES/Freemium_capp_global_20200101-000000.tar.gz" -C "$CAPP_FIX/full" capp
tar czf "$ARCHIVES/CAPP_20200102-000000.tar.gz" -C "$CAPP_FIX/delta" 20200102-000000
tar czf "$ARCHIVES/Freemium_cass_global_20200101-000000.tar.gz" -C "$CASS_FIX/full" cass
tar czf "$ARCHIVES/CASS_20200103-000000.tar.gz" -C "$CASS_FIX/delta" 20200103-000000
chmod 644 "$ARCHIVES"/*.tar.gz
docker run --rm --network "$P" -v "$ARCHIVES:/data/dila:ro" \
    -e ALEX_MCP_DB_URL=jdbc:postgresql://db:5432/legi -e ALEX_MCP_DB_USER=legi -e ALEX_MCP_DB_PASSWORD="$PASS" \
    -e ALEX_MCP_ES_URL=http://es:9200 -e ALEX_MCP_ES_USER=elastic -e ALEX_MCP_ES_PASSWORD="$PASS" -e ALEX_MCP_DILA_DIR=/data/dila \
    "$API_IMAGE" import Freemium_legi_global_20200101-000000.tar.gz LEGI_20200102-000000.tar.gz \
    Freemium_capp_global_20200101-000000.tar.gz CAPP_20200102-000000.tar.gz \
    Freemium_cass_global_20200101-000000.tar.gz CASS_20200103-000000.tar.gz \
    > "$ARCHIVES/import.log" 2>&1 || { tail -40 "$ARCHIVES/import.log"; fail "importer exited with an error"; }

# the imported fixture article now flows through the MCP server too (tools -> services -> Postgres)
mcp '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"legifrance_consulter","arguments":{"id":"LEGIARTI000006584697"}}}' > /tmp/mcp-call.json
if grep -q '"isError":true' /tmp/mcp-call.json; then fail "mcp legifrance_consulter: $(cat /tmp/mcp-call.json)"; fi
grep -q 'LEGIARTI000006584697' /tmp/mcp-call.json || fail "mcp legifrance_consulter: no article ($(cat /tmp/mcp-call.json))"
echo "mcp: legifrance_consulter served from the imported data"
# Légifrance search: the imported fixture article answers by number and by full text. It is ABROGE (in force
# 2007-01-01 → 2009-05-14): « en vigueur » searches (CODE_ETAT, ALL) keep the versions in force today only, so
# search CODE_DATE, every version (the REST contract has no enVigueur: the fond decides).
search() { curl -fsS -X POST -H 'Content-Type: application/json' -d "$1" "http://127.0.0.1:$API_PORT/legifrance/search"; }
body=$(search '{"fond":"CODE_DATE","recherche":{"champs":[{"typeChamp":"NUM_ARTICLE","operateur":"ET","criteres":[{"valeur":"L641-7","operateur":"ET","typeRecherche":"UN_DES_MOTS"}]}],"pageNumber":1,"pageSize":10}}')
grep -q 'LEGIARTI000006584697' <<< "$body" || fail "search NUM_ARTICLE: $body"
body=$(search '{"fond":"CODE_DATE","recherche":{"champs":[{"typeChamp":"ALL","operateur":"ET","criteres":[{"valeur":"appellation","operateur":"ET","typeRecherche":"TOUS_LES_MOTS_DANS_UN_CHAMP"}]}],"pageNumber":1,"pageSize":10}}')
grep -q '"totalResultNumber":[1-9]' <<< "$body" || fail "search full text: $body"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
    -d '{"fond":"JURI","recherche":{"champs":[{"typeChamp":"ALL","criteres":[{"valeur":"x"}]}]}}' \
    "http://127.0.0.1:$API_PORT/legifrance/search")
[ "$code" = 501 ] || fail "search fond JURI: $code (expected 501)"
mcp '{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"legifrance_rechercher","arguments":{"recherche":"appellation","fond":"CODE_ETAT"}}}' > /tmp/mcp-lf-search.json
if grep -q '"isError":true' /tmp/mcp-lf-search.json; then fail "mcp legifrance_rechercher: $(cat /tmp/mcp-lf-search.json)"; fi
grep -q 'texte(s) Légifrance' /tmp/mcp-lf-search.json || fail "mcp legifrance_rechercher: $(cat /tmp/mcp-lf-search.json)"
echo "search: NUM_ARTICLE + full text on the imported data, JURI 501, mcp legifrance_rechercher"
runs=$(docker exec "$P-db" psql -U legi -d legi -tAc "select string_agg(dataset || ':' || kind || ':' || status, ',' order by id) from alex_mcp.import_run")
[ "$runs" = "LEGI:FULL:DONE,LEGI:DELTA:DONE,CAPP:FULL:DONE,CAPP:DELTA:DONE,CASS:FULL:DONE,CASS:DELTA:DONE" ] \
    || fail "import runs: $runs"
etat=$(docker exec "$P-db" psql -U legi -d legi -tAc "select etat from alex_mcp_legi.article where id = 'LEGIARTI000006584697'")
[ "$etat" = ABROGE ] || fail "article state after the delta: $etat"
titre=$(docker exec "$P-db" psql -U legi -d legi -tAc "select titre from alex_mcp_legi.decision where id = 'JURITEXT000006950181'")
case "$titre" in *rectificatif*) ;; *) fail "decision after the CAPP delta: $titre";; esac
titre=$(docker exec "$P-db" psql -U legi -d legi -tAc "select titre from alex_mcp_legi.decision where id = 'JURITEXT000055128007'")
case "$titre" in *rectificatif*) ;; *) fail "decision after the CASS delta: $titre";; esac
[ "$(docker exec "$P-db" psql -U legi -d legi -tAc 'select count(*) from alex_mcp_legi.decision')" = 3 ] \
    || fail "decision count after the jurisprudence deltas"
# one JURITEXT id is shipped by both fonds (a DILA duplicate): both copies survive, distinct keys
[ "$(docker exec "$P-db" psql -U legi -d legi -tAc 'select count(*) from alex_mcp_legi.decision where id = '"'"'JURITEXT000006950181'"'"'')" = 2 ] \
    || fail "decision copies of the duplicated id"
es_count() {
    docker exec "$P-es" curl -fsS -u "elastic:$PASS" "http://127.0.0.1:9200/$1/_count" \
        | python3 -c 'import json, sys; print(json.load(sys.stdin)["count"])' 2>/dev/null || echo error
}
[ "$(es_count legi_articles)" = 1 ] || fail "legi_articles count: $(es_count legi_articles)"
[ "$(es_count legi_textes)" = 2 ] || fail "legi_textes count: $(es_count legi_textes)"
[ "$(es_count legi_decisions)" = 3 ] || fail "legi_decisions count: $(es_count legi_decisions)"
# /stats: platform counters from Postgres (docs/STATS.md), public, cached 24h, ETag/304
stats=$(curl -fsS "http://127.0.0.1:$API_PORT/stats")
grep -q '"legifrance"' <<< "$stats" || fail "/stats: no legifrance block ($stats)"
grep -q '"jurisprudence"' <<< "$stats" || fail "/stats: no jurisprudence block ($stats)"
grep -q '"judilibre"' <<< "$stats" || fail "/stats: no judilibre block ($stats)"
dec=$(python3 -c 'import json,sys; print(json.load(sys.stdin)["jurisprudence"]["decisions"])' <<< "$stats")
[ "$dec" = 3 ] || fail "/stats jurisprudence.decisions: $dec (expected 3)"
art=$(python3 -c 'import json,sys; print(json.load(sys.stdin)["legifrance"]["articles"])' <<< "$stats")
[ "$art" -ge 1 ] || fail "/stats legifrance.articles: $art (expected >= 1)"
hdr=$(curl -fsS -D - -o /dev/null "http://127.0.0.1:$API_PORT/stats" | tr -d '\r')
etag=$(awk -F': ' 'tolower($1)=="etag"{print $2}' <<< "$hdr")
[ -n "$etag" ] || fail "/stats: no ETag header"
grep -qi '^cache-control:.*max-age=86400' <<< "$hdr" || fail "/stats: Cache-Control not 24h ($(grep -i '^cache-control' <<< "$hdr"))"
code=$(curl -s -o /dev/null -w '%{http_code}' -H "If-None-Match: $etag" "http://127.0.0.1:$API_PORT/stats")
[ "$code" = 304 ] || fail "/stats If-None-Match: $code (expected 304)"
echo "stats: /stats counters (decisions=3), ETag/304, Cache-Control 24h"
rm -rf "$ARCHIVES"
echo "importer: LEGI + CAPP + CASS full/delta into Postgres, Elasticsearch indexed"

echo "== 3. web ($WEB_IMAGE)"
docker run -d --name "$P-web" -p "127.0.0.1:$WEB_PORT:8080" -e API_URL=https://api.example.test "$WEB_IMAGE" >/dev/null
for _ in $(seq 30); do curl -fsS "http://127.0.0.1:$WEB_PORT/healthz" >/dev/null 2>&1 && break; sleep 1; done
# Le site est pré-rendu (AnalogJS) : chaque route est un fichier, une route inconnue est une vraie 404.
grep -q '<app-root' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/")" || fail "index.html"
grep -q '<h1' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/")" || fail "index.html pré-rendu (pas de <h1>)"
grep -q '<h1' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/tarifs")" || fail "/tarifs non pré-rendu"
grep -q 'Ressources' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/ressources")" || fail "/ressources non pré-rendu"
# un lien portant une ancre ou une requête, passé tel quel à routerLink, sort encodé (%23, %3F)
# et sa cible n'existe pas: voir frontend/src/app/ui/link.ts
if grep -qE 'href="[^"]*(%23|%3F)' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/")"; then
    fail "index.html: lien interne encodé (%23, %3F) - ancre ou requête à découper avec parseLink"
fi
grep -qF '"apiUrl":"https://api.example.test"' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/config.json")" || fail "config.json"
# les ancres que le site se promet entre pages doivent exister sur la page visée
for a in "/fonctionnalites#mcp" "/sources#corpora-h" "/sources#legi" "/sources#cass" "/sources#capp" "/sources#judilibre"; do
    page=${a%%#*}; frag=${a#*#}
    grep -q "id=\"$frag\"" <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT$page")" \
        || fail "ancre #$frag absente de $page (lien interne cassé)"
done
grep -q 'mcp.alex-app.fr/tarifs' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/sitemap.xml")" || fail "sitemap.xml"
grep -q 'Sitemap:' <<< "$(curl -fsS "http://127.0.0.1:$WEB_PORT/robots.txt")" || fail "robots.txt"
code=$(curl -s -o "$ROOT/.smoke-404.html" -w '%{http_code}' "http://127.0.0.1:$WEB_PORT/some/deep/link")
[ "$code" = 404 ] || fail "/some/deep/link: $code (expected 404)"
grep -q '<app-root' "$ROOT/.smoke-404.html" || fail "page 404 non rendue"
rm -f "$ROOT/.smoke-404.html"
echo "web: pages pré-rendues, config.json, sitemap, 404"

echo "SMOKE OK: $API_IMAGE $WEB_IMAGE"
