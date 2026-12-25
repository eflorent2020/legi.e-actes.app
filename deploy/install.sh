#!/usr/bin/env bash
# Install or update mcp.e-actes.app ON THE HOST, behind its shared edge Caddy (DEPLOY.md). As root, e.g.:
#   ssh root@poney.pianoml.org 'bash -s' < deploy/install.sh                        # follow :main
#   ssh root@poney.pianoml.org 'ALEX_MCP_IMAGE_TAG=1.0.0 bash -s' < deploy/install.sh   # pin a release
# Idempotent. Steps (each one checks before it changes anything):
#   1. prerequisites: the edge Caddyfile imports sites/*.caddy, edge network + Caddy container exist,
#      both DNS names point here
#   2. compose files + Caddy site fetched from GitHub (ALEX_MCP_REF); .env created once (generated passwords,
#      chmod 600), on updates only the image lines are rewritten; data directories on the host disk
#   3. docker compose pull + up (never builds on the host), wait until every service is healthy
#   4. nightly sync: systemd legi-sync.service + legi-sync.timer installed and enabled
#   5. Caddy site installed, `caddy validate` BEFORE `caddy reload` (the edge serves other sites: on a
#      validation failure our file is reverted and nothing is reloaded)
#   6. public checks over HTTPS
#   7. autodeploy: /usr/local/sbin/legi-autodeploy + its timer, enabled once the checks above have passed
set -euo pipefail

REPO=${ALEX_MCP_REPO:-eflorent2020/legi.e-actes.app}
REF=${ALEX_MCP_REF:-main}                             # git ref for the compose files + Caddy site
IMAGE_TAG=${ALEX_MCP_IMAGE_TAG:-main}                 # :main follows main; pin X.Y.Z for releases
DIR=${ALEX_MCP_DIR:-/opt/alex/alex_mcp}
WEB_DOMAIN=${ALEX_MCP_WEB_DOMAIN:-mcp.e-actes.app}
API_DOMAIN=${ALEX_MCP_API_DOMAIN:-api.legi.e-actes.app}
LEGACY_DOMAIN=${ALEX_MCP_LEGACY_DOMAIN:-legi.e-actes.app}   # former site domain: 301 to $WEB_DOMAIN, /mcp* still answers
DATA_DIR=${ALEX_MCP_DATA_DIR:-$DIR/data}
CADDY_DIR=${CADDY_DIR:-/opt/pianoml/edge/caddy}
CADDY_CONTAINER=${CADDY_CONTAINER:-pianoml-edge-caddy-1}
EDGE_NETWORK=${EDGE_NETWORK:-pianoml-edge}

log() { printf '\n== %s\n' "$*"; }
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
[ "$(id -u)" = 0 ] || die "run as root"
OWNER=${REPO%%/*}
API_IMAGE="ghcr.io/${OWNER,,}/mcp-api:${IMAGE_TAG}"
WEB_IMAGE="ghcr.io/${OWNER,,}/mcp-web:${IMAGE_TAG}"
RAW="https://raw.githubusercontent.com/${REPO}/${REF}"

log "1. prerequisites"
grep -q '^[[:space:]]*import sites/\*\.caddy' "$CADDY_DIR/Caddyfile" \
    || die "$CADDY_DIR/Caddyfile does not import sites/*.caddy"
docker network inspect "$EDGE_NETWORK" >/dev/null 2>&1 || die "docker network $EDGE_NETWORK missing"
# The stack's private network keeps its former name for e-actes.app (docker-compose.prod.yml): external, so created here.
docker network inspect legi_default >/dev/null 2>&1 || docker network create legi_default >/dev/null
[ "$(docker inspect -f '{{.State.Running}}' "$CADDY_CONTAINER" 2>/dev/null)" = true ] \
    || die "Caddy container $CADDY_CONTAINER is not running"
for domain in "$WEB_DOMAIN" "$API_DOMAIN"; do
    resolved=$(getent ahostsv4 "$domain" | awk 'NR==1 {print $1}')
    [ -n "$resolved" ] || die "$domain does not resolve (create the A record first: Let's Encrypt rate limits)"
    grep -qx "$resolved" < <(hostname -I | tr ' ' '\n') || die "$domain resolves to $resolved, not this host"
done
# The 301 block is only worth keeping while the old name still points here; otherwise Caddy would knock
# on Let's Encrypt forever for a domain nobody uses.
if ! getent ahostsv4 "$LEGACY_DOMAIN" >/dev/null 2>&1; then
    echo "note: $LEGACY_DOMAIN no longer resolves — drop its site block from deploy/caddy/mcp.caddy"
fi
[ "$(sysctl -n vm.max_map_count)" -ge 262144 ] || die "vm.max_map_count < 262144 (Elasticsearch)"
echo "ok"

log "2. files in $DIR (ref $REF)"
install -d -m 0755 "$DIR" "$DIR/deploy/caddy"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for file in docker-compose.yml docker-compose.prod.yml deploy/caddy/mcp.caddy \
        deploy/systemd/legi-sync.service deploy/systemd/legi-sync.timer \
        deploy/systemd/legi-judilibre-resume.service deploy/systemd/legi-judilibre-resume.timer \
        deploy/autodeploy.sh deploy/systemd/legi-autodeploy.service deploy/systemd/legi-autodeploy.timer; do
    curl -fsSL "$RAW/$file" -o "$tmp/$(basename "$file")" || die "cannot fetch $RAW/$file"
done
install -m 0644 "$tmp/docker-compose.yml" "$tmp/docker-compose.prod.yml" "$DIR/"
install -m 0644 "$tmp/mcp.caddy" "$DIR/deploy/caddy/mcp.caddy"
install -d -m 0755 "$DIR/deploy/systemd"
install -m 0644 "$tmp/legi-sync.service" "$tmp/legi-sync.timer" "$DIR/deploy/systemd/"
install -m 0644 "$tmp/legi-judilibre-resume.service" "$tmp/legi-judilibre-resume.timer" "$DIR/deploy/systemd/"
install -m 0755 "$tmp/autodeploy.sh" "$DIR/deploy/autodeploy.sh"
install -m 0644 "$tmp/legi-autodeploy.service" "$tmp/legi-autodeploy.timer" "$DIR/deploy/systemd/"
cd "$DIR"

set_env() {  # key value: rewrite or append one .env line
    if grep -q "^$1=" .env; then sed -i "s|^$1=.*|$1=$2|" .env; else echo "$1=$2" >> .env; fi
}
if [ ! -f .env ]; then
    umask 077
    cat > .env <<ENV
# Created by deploy/install.sh on $(date -u +%Y-%m-%dT%H:%M:%SZ). Reference: .env.example
COMPOSE_PROJECT_NAME=alex_mcp
COMPOSE_FILE=docker-compose.yml:docker-compose.prod.yml
EDGE_NETWORK=$EDGE_NETWORK
ALEX_MCP_DATA_DIR=$DATA_DIR
POSTGRES_PASSWORD=$(openssl rand -hex 24)
ELASTIC_PASSWORD=$(openssl rand -hex 24)
ALEX_MCP_API_URL=https://$API_DOMAIN
ALEX_MCP_CORS_ORIGINS=https://$WEB_DOMAIN
# Host: 12 cores / 31 GB shared with PianoML and the OCR API.
ES_HEAP=3g
ES_MEM_LIMIT=6g
PG_SHARED_BUFFERS=1GB
PG_EFFECTIVE_CACHE_SIZE=3GB
PG_MEM_LIMIT=4g
API_MEM_LIMIT=2g
ENV
    umask 022
    echo "created .env (passwords generated)"
else
    echo "kept existing .env"
fi
set_env ALEX_MCP_API_IMAGE "$API_IMAGE"
set_env ALEX_MCP_WEB_IMAGE "$WEB_IMAGE"
# A domain move has to reach the running containers too: .env is created once and kept afterwards, so
# without these two lines the API would still advertise, and the browser would still be allowed, the
# old origin only.
set_env ALEX_MCP_API_URL "https://$API_DOMAIN"
set_env ALEX_MCP_CORS_ORIGINS "https://$WEB_DOMAIN"
# The JUDILIBRE proxy credentials (a PISTE app subscribed to JUDILIBRE), when passed in install.sh's
# environment; .env keeps them afterwards (they never live in the repository).
if [ -n "${ALEX_MCP_JUDILIBRE_CLIENT_ID:-}" ]; then set_env ALEX_MCP_JUDILIBRE_CLIENT_ID "$ALEX_MCP_JUDILIBRE_CLIENT_ID"; fi
if [ -n "${ALEX_MCP_JUDILIBRE_CLIENT_SECRET:-}" ]; then set_env ALEX_MCP_JUDILIBRE_CLIENT_SECRET "$ALEX_MCP_JUDILIBRE_CLIENT_SECRET"; fi
chmod 600 .env
install -d -m 0700 -o 70 -g 70 "$DATA_DIR/postgres"      # postgres (alpine) runs as uid 70; 18+ only chowns PGDATA below it
install -d -m 0770 -o 1000 -g 0 "$DATA_DIR/elasticsearch"  # elasticsearch runs as uid 1000, gid 0
install -d -m 0755 -o 10001 -g 10001 "$DATA_DIR/dila"      # importer (mcp-api image user) keeps the DILA archives
chown -R 10001:10001 "$DATA_DIR/dila"
install -d -m 0755 -o 10001 -g 10001 "$DATA_DIR/judilibre" # importer keeps the JUDILIBRE replay archives

# </dev/null on every docker call: when this script is piped in (`ssh ... 'bash -s' < install.sh`),
# stdin IS the script, and a docker command would swallow the rest of it.
log "3. pull + up ($API_IMAGE, $WEB_IMAGE)"
docker compose pull --quiet </dev/null
docker compose up -d --no-build --remove-orphans </dev/null
echo -n "waiting for healthy services"
for _ in $(seq 90); do
    unhealthy=$(docker compose ps --format '{{.Service}} {{.Health}}' </dev/null | awk '$2 != "healthy"')
    [ -z "$unhealthy" ] && break
    echo -n .; sleep 3
done
echo
docker compose ps </dev/null
[ -z "$unhealthy" ] || { docker compose logs --tail 30 </dev/null; die "not healthy: $unhealthy"; }
docker compose exec -T api curl -fsS http://127.0.0.1:8080/healthz/readiness </dev/null && echo

log "4. nightly sync (systemd)"
if ! cmp -s deploy/systemd/legi-sync.service /etc/systemd/system/legi-sync.service \
        || ! cmp -s deploy/systemd/legi-sync.timer /etc/systemd/system/legi-sync.timer; then
    install -m 0644 deploy/systemd/legi-sync.service deploy/systemd/legi-sync.timer /etc/systemd/system/
    systemctl daemon-reload
fi
systemctl enable --now legi-sync.timer
for unit in legi-judilibre-resume.service legi-judilibre-resume.timer; do
    if ! cmp -s "deploy/systemd/$unit" "/etc/systemd/system/$unit"; then
        install -m 0644 "deploy/systemd/$unit" /etc/systemd/system/
        systemctl daemon-reload
    fi
done
systemctl enable --now legi-judilibre-resume.timer
# `|| true`: head closing the pipe early gives systemctl a SIGPIPE, and `set -o pipefail` would
# abort the whole deploy on that cosmetic line (observed twice: exit 141 after step 4).
systemctl list-timers legi-sync.timer --no-pager | head -2 || true

log "5. Caddy site"
site="$CADDY_DIR/sites/mcp.caddy"
legacy="$CADDY_DIR/sites/legi.caddy"   # the file mcp.caddy replaces: both loaded would declare each host twice
previous=""
if [ -f "$site" ]; then previous=$(cat "$site"); fi
legacy_backup=""
if [ "$previous" = "$(cat deploy/caddy/mcp.caddy)" ] && [ ! -e "$legacy" ]; then
    echo "site file unchanged: no reload"
else
    install -m 0644 deploy/caddy/mcp.caddy "$site"
    if [ -e "$legacy" ]; then legacy_backup=$(cat "$legacy"); rm -f "$legacy"; fi
    if docker exec "$CADDY_CONTAINER" caddy validate --config /etc/caddy/Caddyfile </dev/null >/dev/null 2>&1; then
        docker exec "$CADDY_CONTAINER" caddy reload --config /etc/caddy/Caddyfile </dev/null
        echo "validated + reloaded"
    else
        if [ -n "$previous" ]; then printf '%s\n' "$previous" > "$site"; else rm -f "$site"; fi
        if [ -n "$legacy_backup" ]; then printf '%s\n' "$legacy_backup" > "$legacy"; fi
        docker exec "$CADDY_CONTAINER" caddy validate --config /etc/caddy/Caddyfile </dev/null || true
        die "caddy validate failed: our site file was reverted, nothing reloaded"
    fi
fi

log "6. public checks"
for _ in $(seq 30); do
    curl -fsS "https://$API_DOMAIN/healthz" >/dev/null 2>&1 && break
    sleep 2  # first load: Let's Encrypt issuance
done
curl -fsS "https://$API_DOMAIN/healthz/readiness" && echo
curl -fsS "https://$WEB_DOMAIN/config.json" && echo
curl -fsS -o /dev/null -w "swagger: %{http_code}\n" "https://$API_DOMAIN/legifrance-v2.json"
curl -fsS -o /dev/null -w "judilibre: %{http_code}\n" "https://$API_DOMAIN/judilibre.json"
# The MCP server is guarded by e-actes DPoP tokens (e-actes.app/DESIGN.md §2): an anonymous initialize
# must be challenged, on both hosts that serve /mcp.
for host in "$WEB_DOMAIN" "$API_DOMAIN"; do
    code=$(curl -s -o /dev/null -D /tmp/mcp-challenge.h -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
        -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}' \
        "https://$host/mcp")
    [ "$code" = 401 ] || die "https://$host/mcp: $code (expected the 401 DPoP challenge)"
    grep -qi '^www-authenticate: DPoP error="invalid_token", algs="ES256"' /tmp/mcp-challenge.h \
        || die "https://$host/mcp: no DPoP challenge header"
done
rm -f /tmp/mcp-challenge.h
echo "mcp: https://$WEB_DOMAIN/mcp challenges anonymous calls (e-actes DPoP tokens, both domains)"

log "7. autodeploy (systemd)"
install -m 0755 "$DIR/deploy/autodeploy.sh" /usr/local/sbin/legi-autodeploy
if ! cmp -s "$DIR/deploy/systemd/legi-autodeploy.service" /etc/systemd/system/legi-autodeploy.service \
        || ! cmp -s "$DIR/deploy/systemd/legi-autodeploy.timer" /etc/systemd/system/legi-autodeploy.timer; then
    install -m 0644 "$DIR/deploy/systemd/legi-autodeploy.service" "$DIR/deploy/systemd/legi-autodeploy.timer" \
        /etc/systemd/system/
    systemctl daemon-reload
    echo "units installed"
fi
systemctl enable --now legi-autodeploy.timer
if grep -qE '^(LEGI_(API|WEB)_IMAGE)=.*:[0-9]' .env; then
    echo "note: .env pins a version, so the timer will find nothing new. To follow main, set the"
    echo "      image lines to :main (the default of this script) and run it again."
else
    echo "following: $(grep -m1 '^ALEX_MCP_API_IMAGE=' .env)"
fi
cat <<EOF

Deployed $API_IMAGE + $WEB_IMAGE: https://$WEB_DOMAIN  https://$API_DOMAIN
Data: the timer imports new DILA archives nightly; to run it now: systemctl start legi-sync.service
  (follow with journalctl -u legi-sync.service -f)
Images: legi-autodeploy.timer recreates api/web within 3 min of a push to main
  (kill switch: ENABLED=0 in $DIR/autodeploy.env)
Next, from a workstation with the GitHub CLI:
  gh workflow run e2e.yaml --repo $REPO && gh run watch --repo $REPO
EOF
